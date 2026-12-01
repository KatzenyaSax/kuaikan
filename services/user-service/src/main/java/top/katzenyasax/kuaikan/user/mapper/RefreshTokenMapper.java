package top.katzenyasax.kuaikan.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import top.katzenyasax.kuaikan.user.domain.RefreshToken;

import java.time.LocalDateTime;

@Mapper
public interface RefreshTokenMapper extends BaseMapper<RefreshToken> {

    @Delete("DELETE FROM t_refresh_token WHERE expires_at < #{before} LIMIT 1000")
    int deleteExpiredBatch(@Param("before") LocalDateTime before);
}
