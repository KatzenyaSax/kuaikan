import { LoginForm } from '@/features/auth/login-form'
import { Clipping, Inside } from '@/features/rank/edition'

export function LoginPage() {
  return (
    <div className="account-spread">
      <LoginForm />
      <aside><Clipping /><Inside skipLead /></aside>
    </div>
  )
}
