import { RegisterForm } from '@/features/auth/register-form'
import { Clipping, Inside } from '@/features/rank/edition'

export function RegisterPage() {
  return (
    <div className="account-spread">
      <RegisterForm />
      <aside><Clipping /><Inside skipLead /></aside>
    </div>
  )
}
