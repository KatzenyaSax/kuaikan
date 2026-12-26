/**
 * 社群精密色彩标识引擎（Community Signal Chroma）。
 *
 * 每个社群按规范名称确定性映射到一个高饱和度的建筑级信号色（非浑浊渐变），
 * 用于 3px 索引条、方形注册色点、社群编号与可选的社群跟色模式。
 */

export type AuroraChroma = {
  id: string
  code: string
  name: string
  darkPrimary: string
  darkSecondary: string
  darkTertiary: string
  lightPrimary: string
  lightSecondary: string
  lightTertiary: string
  rgbDark: string
  rgbLight: string
  /** 纯净信号色（兼容历史 gradient 字段，渲染为锐利纯色或极简双段） */
  gradient: string
  /** 深色下置于该色上的反色字 */
  fgOnDark: string
}

export const DEFAULT_CHROMA: AuroraChroma = {
  id: 'signal-volt',
  code: 'S00',
  name: '酸性脉冲',
  darkPrimary: '#D4FF00',
  darkSecondary: '#38BDF8',
  darkTertiary: '#FF3B00',
  lightPrimary: '#FF3B00',
  lightSecondary: '#0047FF',
  lightTertiary: '#111111',
  rgbDark: '212, 255, 0',
  rgbLight: '255, 59, 0',
  gradient: '#D4FF00',
  fgOnDark: '#09090B',
}

export const COMMUNITY_PALETTES: readonly AuroraChroma[] = [
  {
    id: 'volt-lime',
    code: 'C01',
    name: '酸柠电脉冲',
    darkPrimary: '#D4FF00',
    darkSecondary: '#A3E635',
    darkTertiary: '#22C55E',
    lightPrimary: '#4D7C0F',
    lightSecondary: '#15803D',
    lightTertiary: '#166534',
    rgbDark: '212, 255, 0',
    rgbLight: '77, 124, 15',
    gradient: '#84CC16',
    fgOnDark: '#09090B',
  },
  {
    id: 'swiss-vermilion',
    code: 'C02',
    name: '国际信号橙',
    darkPrimary: '#FF4D00',
    darkSecondary: '#FB923C',
    darkTertiary: '#F59E0B',
    lightPrimary: '#E03E00',
    lightSecondary: '#EA580C',
    lightTertiary: '#C2410C',
    rgbDark: '255, 77, 0',
    rgbLight: '224, 62, 0',
    gradient: '#FF4D00',
    fgOnDark: '#FFFFFF',
  },
  {
    id: 'klein-cobalt',
    code: 'C03',
    name: '克莱因蓝图',
    darkPrimary: '#4F8BFF',
    darkSecondary: '#38BDF8',
    darkTertiary: '#6366F1',
    lightPrimary: '#0047FF',
    lightSecondary: '#0284C7',
    lightTertiary: '#1D4ED8',
    rgbDark: '79, 139, 255',
    rgbLight: '0, 71, 255',
    gradient: '#2563EB',
    fgOnDark: '#FFFFFF',
  },
  {
    id: 'laser-magenta',
    code: 'C04',
    name: '激光品红',
    darkPrimary: '#FF2A6D',
    darkSecondary: '#F472B6',
    darkTertiary: '#C026D3',
    lightPrimary: '#D9044B',
    lightSecondary: '#BE185D',
    lightTertiary: '#9D174D',
    rgbDark: '255, 42, 109',
    rgbLight: '217, 4, 75',
    gradient: '#E11D48',
    fgOnDark: '#FFFFFF',
  },
  {
    id: 'cyan-phosphor',
    code: 'C05',
    name: '荧光青磷',
    darkPrimary: '#00E5FF',
    darkSecondary: '#2DD4BF',
    darkTertiary: '#38BDF8',
    lightPrimary: '#00838F',
    lightSecondary: '#0F766E',
    lightTertiary: '#0369A1',
    rgbDark: '0, 229, 255',
    rgbLight: '0, 131, 143',
    gradient: '#0891B2',
    fgOnDark: '#09090B',
  },
  {
    id: 'amber-phosphor',
    code: 'C06',
    name: '示波器琥珀',
    darkPrimary: '#FFB800',
    darkSecondary: '#F59E0B',
    darkTertiary: '#EA580C',
    lightPrimary: '#B45309',
    lightSecondary: '#D97706',
    lightTertiary: '#92400E',
    rgbDark: '255, 184, 0',
    rgbLight: '180, 83, 9',
    gradient: '#D97706',
    fgOnDark: '#09090B',
  },
  {
    id: 'emerald-laser',
    code: 'C07',
    name: '翡翠信号绿',
    darkPrimary: '#10B981',
    darkSecondary: '#34D399',
    darkTertiary: '#06B6D4',
    lightPrimary: '#047857',
    lightSecondary: '#059669',
    lightTertiary: '#0F766E',
    rgbDark: '16, 185, 129',
    rgbLight: '4, 120, 87',
    gradient: '#059669',
    fgOnDark: '#09090B',
  },
  {
    id: 'ultraviolet',
    code: 'C08',
    name: '紫外光谱',
    darkPrimary: '#A855F7',
    darkSecondary: '#818CF8',
    darkTertiary: '#EC4899',
    lightPrimary: '#7E22CE',
    lightSecondary: '#6D28D9',
    lightTertiary: '#4F46E5',
    rgbDark: '168, 85, 247',
    rgbLight: '126, 34, 206',
    gradient: '#7C3AED',
    fgOnDark: '#FFFFFF',
  },
]

function hashString(input: string): number {
  let h = 2166136261
  for (let i = 0; i < input.length; i++) {
    h ^= input.charCodeAt(i)
    h = Math.imul(h, 16777619)
  }
  return Math.abs(h)
}

export function getCommunityChroma(seed?: string | null): AuroraChroma {
  if (!seed || !seed.trim()) return DEFAULT_CHROMA
  const idx = hashString(seed.trim().toLowerCase()) % COMMUNITY_PALETTES.length
  return COMMUNITY_PALETTES[idx] ?? DEFAULT_CHROMA
}

export function getUserChroma(seed?: string | null): AuroraChroma {
  return getCommunityChroma(seed)
}

export const MESSAGE_SEMANTICS = {
  LIKE: {
    label: '赞',
    color: '#FF4558',
    lightColor: '#DC2626',
    bg: 'rgba(255, 69, 88, 0.12)',
    border: 'rgba(255, 69, 88, 0.38)',
    gradient: '#E11D48',
  },
  COMMENT: {
    label: '评论',
    color: '#38BDF8',
    lightColor: '#0284C7',
    bg: 'rgba(56, 189, 248, 0.12)',
    border: 'rgba(56, 189, 248, 0.38)',
    gradient: '#0284C7',
  },
  MENTION: {
    label: '@',
    color: '#A855F7',
    lightColor: '#7C3AED',
    bg: 'rgba(168, 85, 247, 0.12)',
    border: 'rgba(168, 85, 247, 0.38)',
    gradient: '#7C3AED',
  },
  FOLLOW: {
    label: '关注',
    color: '#22C55E',
    lightColor: '#15803D',
    bg: 'rgba(34, 197, 94, 0.12)',
    border: 'rgba(34, 197, 94, 0.38)',
    gradient: '#16A34A',
  },
  SYSTEM: {
    label: '系统',
    color: '#F59E0B',
    lightColor: '#B45309',
    bg: 'rgba(245, 158, 11, 0.12)',
    border: 'rgba(245, 158, 11, 0.38)',
    gradient: '#D97706',
  },
} as const
