import { clsx, type ClassValue } from 'clsx'

/**
 * 轻量 className 合并（~300 B，取代 28 KB 的 tailwind-merge，零运行时正则解析开销）。
 * 组件内部通过结构化 variant/size props 控制样式，避免调用侧传入冲突原子类。
 */
export function cn(...inputs: ClassValue[]): string {
  return clsx(inputs)
}
