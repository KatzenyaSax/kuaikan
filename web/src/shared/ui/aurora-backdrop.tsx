/**
 * 全站零开销精密画布背景（0 backdrop-filter · 0 GPU blur 层 · 0 重绘动画）。
 *
 * 使用极低对比度制图微点阵与顶部 2px 信号发丝线，构建高精密编辑空间感，
 * 滚动与缩放全程保持 120fps 零合成器负担。
 */
export function AuroraBackdrop() {
  return (
    <div
      aria-hidden="true"
      className="pointer-events-none fixed inset-0 -z-10 select-none overflow-hidden"
    >
      {/* 制图精密微点阵（仅单层纯 CSS radial-gradient，零模糊） */}
      <div
        className="absolute inset-0"
        style={{
          backgroundImage: 'radial-gradient(var(--grid-dot) 1px, transparent 1px)',
          backgroundSize: '28px 28px',
        }}
      />

      {/* 顶部极细信号校准线 */}
      <div
        className="absolute inset-x-0 top-0 h-[2px]"
        style={{ backgroundColor: 'var(--accent)', opacity: 0.85 }}
      />
    </div>
  )
}
