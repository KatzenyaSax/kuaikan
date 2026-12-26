import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { ArrowRight, Lock, Mail } from 'lucide-react'
import { useAiStore } from '@/features/ai/ai-store'
import { authErrorMessage } from '@/features/auth/auth-error'
import { useSession } from '@/features/auth/session'
import { Button } from '@/shared/ui/button'
import { Field, Input } from '@/shared/ui/field'
import { Toast } from '@/shared/ui/toast'

export function LoginForm() {
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const login = useSession((s) => s.login)
  const logoutReason = useSession((s) => s.logoutReason)
  const clearSession = useSession((s) => s.clear)
  const clearLogoutReason = () => clearSession(null)

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const ask = params.get('ask') === '1'
  const returnTo = params.get('returnTo')
  const safeReturnTo =
    returnTo && returnTo.startsWith('/') && !returnTo.startsWith('//') ? returnTo : '/'

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      await login(email.trim(), password)
      void navigate(safeReturnTo, { replace: true })
      if (ask) useAiStore.getState().openDrawer()
    } catch (err) {
      setError(authErrorMessage(err))
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="subscriber">
      <div className="kicker">{ask ? "问一问 · 订户" : "订户"}</div>
      <h1>邮箱与密码</h1>
      <div>
        <div className="mb-4 space-y-2.5">
          {logoutReason === 'password_changed' && (
            <Toast
              tone="success"
              message="密码已修改，全部设备已安全退出，请使用新密码重新登录。"
              testId="login-notice"
              onClose={clearLogoutReason}
            />
          )}
          {logoutReason === 'banned' && (
            <Toast
              tone="danger"
              message="该账号已被封禁，暂无法登录。你仍可以游客身份浏览全部公开内容。"
              testId="session-notice"
              onClose={clearLogoutReason}
            />
          )}
          {logoutReason === 'expired' && (
            <Toast
              tone="info"
              message="登录状态已过期，请重新登录。"
              testId="session-notice"
              onClose={clearLogoutReason}
            />
          )}
          {error && <Toast tone="danger" message={error} testId="toast-error" />}
        </div>

        <form
          data-testid="login-form"
          onSubmit={(e) => void handleSubmit(e)}
          className="space-y-4"
        >
          <Field label="邮箱地址" htmlFor="login-email">
            <div className="relative">
              <Mail className="pointer-events-none absolute top-1/2 left-3.5 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
              <Input
                id="login-email"
                type="email"
                autoComplete="email"
                data-testid="field-email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="you@example.com"
                className="pl-10"
                required
              />
            </div>
          </Field>

          <Field label="密码" htmlFor="login-password">
            <div className="relative">
              <Lock className="pointer-events-none absolute top-1/2 left-3.5 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
              <Input
                id="login-password"
                type="password"
                autoComplete="current-password"
                data-testid="field-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="输入密码"
                className="pl-10"
                required
              />
            </div>
          </Field>

          <Button
            type="submit"
            size="lg"
            data-testid="btn-submit"
            disabled={submitting}
            className="mt-2 w-full"
          >
            <span>{submitting ? '正在验证身份…' : '登录'}</span>
            <ArrowRight className="h-4 w-4" />
          </Button>
        </form>

        <p className="mt-6 border-t border-[var(--line)] pt-4 font-mono text-xs text-muted-foreground">
          还没有账号？{' '}
          <Link to="/register" className="font-bold text-primary hover:underline">
            立即注册 →
          </Link>
        </p>
      </div>
    </section>
  )
}
