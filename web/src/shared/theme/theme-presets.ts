/**
 * 五套先锋实验刊物配色方案（零渐变泥泞、高反差精密材质，均配暗/亮双极性）：
 * - acid      酸性脉冲（默认：黑曜石 × 电光酸柠 / 档案纸 × 国际信号朱红）
 * - vermilion 国际橙印（纯黑 × 瑞士国际橙 / 刊物白 × 朱砂橙）
 * - klein     电光钴蓝（午夜蓝图 × 克莱因电蓝 / 制图白 × 皇家钴蓝）
 * - magenta   赛博品红（丝绒暗夜 × 激光洋红 / 粉笔白 × 绯红信号）
 * - mono      纯粹水墨（黑曜 × 骨白 / 宣纸白 × 炭黑）
 */

export type ThemePresetId = 'acid' | 'vermilion' | 'klein' | 'magenta' | 'mono'

export type PresetTokens = {
  canvas: string
  surface: string
  surfaceStrong: string
  surfaceHover: string
  input: string
  topbar: string
  accent: string
  accent2: string
  accentRgb: string
  accentFg: string
}

export type ThemePreset = {
  id: ThemePresetId
  code: string
  name: string
  tag: string
  description: string
  defaultFollowCommunity: boolean
  preferredMode?: 'dark' | 'light'
  swatches: readonly [string, string, string]
  dark: PresetTokens
  light: PresetTokens
}

export const THEME_PRESETS: readonly ThemePreset[] = [
  {
    id: 'acid',
    code: 'SIG-01',
    name: '酸性脉冲',
    tag: '默认配色',
    description: '暗夜黑曜石配电光酸柠，亮色切为美术馆档案纸配信号朱红',
    defaultFollowCommunity: false,
    swatches: ['#09090B', '#D4FF00', '#FF3B00'],
    dark: {
      canvas: '#09090B',
      surface: '#0F1014',
      surfaceStrong: '#15171D',
      surfaceHover: '#181A22',
      input: '#0B0C10',
      topbar: 'rgba(9, 9, 11, 0.92)',
      accent: '#D4FF00',
      accent2: '#38BDF8',
      accentRgb: '212, 255, 0',
      accentFg: '#09090B',
    },
    light: {
      canvas: '#F4F3EE',
      surface: '#FBFAF7',
      surfaceStrong: '#FFFFFF',
      surfaceHover: '#EEECE4',
      input: '#EFEDE6',
      topbar: 'rgba(244, 243, 238, 0.94)',
      accent: '#FF3B00',
      accent2: '#0047FF',
      accentRgb: '255, 59, 0',
      accentFg: '#FFFFFF',
    },
  },
  {
    id: 'vermilion',
    code: 'SIG-02',
    name: '国际橙印',
    tag: '瑞士工业',
    description: 'Dieter Rams 精密仪器美学，炭黑底板与国际橙信号键',
    defaultFollowCommunity: false,
    swatches: ['#0B0B0D', '#FF4D00', '#F5F4EF'],
    dark: {
      canvas: '#0B0B0D',
      surface: '#121215',
      surfaceStrong: '#18181D',
      surfaceHover: '#1C1C22',
      input: '#0D0D10',
      topbar: 'rgba(11, 11, 13, 0.92)',
      accent: '#FF4D00',
      accent2: '#F59E0B',
      accentRgb: '255, 77, 0',
      accentFg: '#FFFFFF',
    },
    light: {
      canvas: '#F5F4EF',
      surface: '#FDFCF9',
      surfaceStrong: '#FFFFFF',
      surfaceHover: '#ECEAE2',
      input: '#EEEDE7',
      topbar: 'rgba(245, 244, 239, 0.94)',
      accent: '#E03E00',
      accent2: '#111111',
      accentRgb: '224, 62, 0',
      accentFg: '#FFFFFF',
    },
  },
  {
    id: 'klein',
    code: 'SIG-03',
    name: '电光钴蓝',
    tag: '建筑蓝图',
    description: '高纯度克莱因电蓝 × 工程制图网格，冷静、锋利、适合长文精读',
    defaultFollowCommunity: false,
    swatches: ['#070A12', '#3B82F6', '#0047FF'],
    dark: {
      canvas: '#070A12',
      surface: '#0D121F',
      surfaceStrong: '#131A2C',
      surfaceHover: '#172035',
      input: '#090D17',
      topbar: 'rgba(7, 10, 18, 0.92)',
      accent: '#4F8BFF',
      accent2: '#22D3EE',
      accentRgb: '79, 139, 255',
      accentFg: '#060A14',
    },
    light: {
      canvas: '#F2F5FA',
      surface: '#FAFBFD',
      surfaceStrong: '#FFFFFF',
      surfaceHover: '#E7EDF6',
      input: '#EBF0F7',
      topbar: 'rgba(242, 245, 250, 0.94)',
      accent: '#0047FF',
      accent2: '#0EA5E9',
      accentRgb: '0, 71, 255',
      accentFg: '#FFFFFF',
    },
  },
  {
    id: 'magenta',
    code: 'SIG-04',
    name: '赛博品红',
    tag: '前卫杂志',
    description: '独立潮流刊物级高对比激光品红，锋芒外露的视觉张力',
    defaultFollowCommunity: false,
    swatches: ['#0B080D', '#FF2A6D', '#F8F4F6'],
    dark: {
      canvas: '#0B080D',
      surface: '#130E16',
      surfaceStrong: '#1B1420',
      surfaceHover: '#221828',
      input: '#0E0A11',
      topbar: 'rgba(11, 8, 13, 0.92)',
      accent: '#FF2A6D',
      accent2: '#A855F7',
      accentRgb: '255, 42, 109',
      accentFg: '#FFFFFF',
    },
    light: {
      canvas: '#F8F4F6',
      surface: '#FDFBFC',
      surfaceStrong: '#FFFFFF',
      surfaceHover: '#F1E8EC',
      input: '#F2EAEE',
      topbar: 'rgba(248, 244, 246, 0.94)',
      accent: '#D9044B',
      accent2: '#7E22CE',
      accentRgb: '217, 4, 75',
      accentFg: '#FFFFFF',
    },
  },
  {
    id: 'mono',
    code: 'SIG-05',
    name: '纯粹水墨',
    tag: '极端克制',
    description: '零多余色相的纯黑白印刷美学，把 100% 注意力还给文字本身',
    defaultFollowCommunity: false,
    swatches: ['#080808', '#737373', '#F5F5F3'],
    dark: {
      canvas: '#080808',
      surface: '#101010',
      surfaceStrong: '#171717',
      surfaceHover: '#1D1D1D',
      input: '#0B0B0B',
      topbar: 'rgba(8, 8, 8, 0.94)',
      accent: '#F5F5F3',
      accent2: '#A3A3A3',
      accentRgb: '245, 245, 243',
      accentFg: '#080808',
    },
    light: {
      canvas: '#F6F6F3',
      surface: '#FCFBF9',
      surfaceStrong: '#FFFFFF',
      surfaceHover: '#ECECE7',
      input: '#EFEFEB',
      topbar: 'rgba(246, 246, 243, 0.94)',
      accent: '#111111',
      accent2: '#525252',
      accentRgb: '17, 17, 17',
      accentFg: '#FFFFFF',
    },
  },
]

export function getPresetById(id: string | null | undefined): ThemePreset {
  return THEME_PRESETS.find((p) => p.id === id) ?? THEME_PRESETS[0]!
}
