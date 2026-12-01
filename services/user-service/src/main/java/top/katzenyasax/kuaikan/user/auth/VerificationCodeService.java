package top.katzenyasax.kuaikan.user.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import top.katzenyasax.kuaikan.common.error.AuthErrorCode;
import top.katzenyasax.kuaikan.common.error.BizException;
import top.katzenyasax.kuaikan.user.config.AuthProperties;

import java.security.SecureRandom;
import java.util.List;

@Service
public class VerificationCodeService {

    private static final Logger log = LoggerFactory.getLogger(VerificationCodeService.class);
    private static final String SCENE_REGISTER = "register";
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final DefaultRedisScript<Long> INCR_EXPIRE_SCRIPT = new DefaultRedisScript<>("""
            local cnt = redis.call('INCR', KEYS[1])
            if cnt == 1 then
              redis.call('EXPIRE', KEYS[1], tonumber(ARGV[1]))
            end
            return cnt
            """, Long.class);

    private final StringRedisTemplate redis;
    private final AuthProperties props;

    public VerificationCodeService(StringRedisTemplate redis, AuthProperties props) {
        this.redis = redis;
        this.props = props;
    }

    /**
     * 生成并写入新验证码。
     */
    public String issueRegisterCode(String email, String ip) {
        // 同邮箱 60 秒一次
        Boolean first = redis.opsForValue()
                .setIfAbsent(AuthKeys.rateByEmail(email), "1", props.getCodeResendInterval());
        if (!Boolean.TRUE.equals(first)) {
            throw new BizException(AuthErrorCode.CODE_TOO_FREQUENT);
        }

        // 同 IP 每小时上限（Lua 原子 INCR + EXPIRE）
        String ipKey = AuthKeys.rateByIp(ip);
        Long ipCount = redis.execute(INCR_EXPIRE_SCRIPT, List.of(ipKey), "3600");
        if (ipCount != null && ipCount > props.getCodeIpHourlyLimit()) {
            throw new BizException(AuthErrorCode.CODE_TOO_FREQUENT);
        }

        String code = randomDigits(props.getCodeLength());
        redis.opsForValue().set(AuthKeys.code(SCENE_REGISTER, email), code, props.getCodeTtl());
        redis.delete(AuthKeys.codeAttempts(SCENE_REGISTER, email));

        log.info("生成注册验证码 email={} codeLength={}", maskEmail(email), code.length());
        return code;
    }

    /**
     * 校验并消费验证码。成功即删除（一次性）。
     */
    public void consumeRegisterCode(String email, String code) {
        String key = AuthKeys.code(SCENE_REGISTER, email);
        String expected = redis.opsForValue().get(key);
        if (expected == null) {
            throw new BizException(AuthErrorCode.CODE_INVALID);
        }

        String tryKey = AuthKeys.codeAttempts(SCENE_REGISTER, email);
        if (!expected.equals(code)) {
            Long attempts = redis.execute(
                    INCR_EXPIRE_SCRIPT,
                    List.of(tryKey),
                    String.valueOf(props.getCodeTtl().toSeconds()));
            if (attempts != null && attempts >= props.getCodeMaxAttempts()) {
                redis.delete(List.of(key, tryKey));
                log.warn("验证码试错次数用尽，已作废 email={}", maskEmail(email));
            }
            throw new BizException(AuthErrorCode.CODE_INVALID);
        }

        redis.delete(List.of(key, tryKey));
    }

    private String randomDigits(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(RANDOM.nextInt(10));
        }
        return sb.toString();
    }

    /** 日志里不打完整邮箱 */
    private String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
