/**
 * 占位入口的**唯一注册表**（`/placeholder/:feature` 的标题来源）。
 */

import type { IconName } from '../components/common/icons'

export interface FeatureInfo {
  key: string
  label: string
}

/** 18 个分区（后端没有分类列表端点 ⇒ 前端常量表，**不补**） */
const CHANNEL_TABLE: ReadonlyArray<readonly [string, string]> = [
  ['bangumi', '番剧'],
  ['guochuang', '国创'],
  ['variety', '综艺'],
  ['animation', '动画'],
  ['kichiku', '鬼畜'],
  ['dance', '舞蹈'],
  ['entertainment', '娱乐'],
  ['tech', '科技数码'],
  ['movie', '电影'],
  ['tv', '电视剧'],
  ['documentary', '纪录片'],
  ['game', '游戏'],
  ['music', '音乐'],
  ['film', '影视'],
  ['knowledge', '知识'],
  ['information', '资讯'],
  ['food', '美食'],
  ['animal', '动物圈'],
]

export interface ChannelItem {
  key: string
  label: string
}

export const CHANNELS: ReadonlyArray<ChannelItem> = CHANNEL_TABLE.map(([key, label]) => ({ key, label }))

const registry: Record<string, FeatureInfo> = {}
for (const [key, label] of CHANNEL_TABLE) {
  registry[key] = { key, label }
}

Object.assign(registry, {
  live: {
    key: 'live',
    label: '直播',
  },
  'game-center': {
    key: 'game-center',
    label: '游戏中心',
  },
  mall: {
    key: 'mall',
    label: '会员购',
  },
  manga: {
    key: 'manga',
    label: '漫画',
  },
  esports: {
    key: 'esports',
    label: '赛事',
  },
  classroom: {
    key: 'classroom',
    label: '课堂',
  },
  message: {
    key: 'message',
    label: '消息',
  },
  popular: {
    key: 'popular',
    label: '热门',
  },
  danmaku: {
    key: 'danmaku',
    label: '弹幕',
  },
  // ★ `space`（UP 空间）已于 2026-10-25 交付（`space.html` + `/space/:id`）⇒ 从本注册表移除。
  //   `/placeholder/space` 因此落到「页面不存在」，真链接在 `adapters/links.ts#spaceHref`。
  // ★ `history` 已于 2026-10-26 交付（`history.html`）⇒ 同样移除；真链接是 `/history`。
  // ★ `favorites` 已于 2026-10-26 交付，2026-11-07（`R-36`）**退役**：收藏夹唯一入口
  //   收敛到个人空间收藏 tab（`/space/me?tab=folders`）；旧 `/favorites` 直接 404。
  // ★ `feed`（动态页）已于 2026-10-27 交付（`dynamic.html` + `/dynamic`）⇒ 同样移除；
  //   真链接是 `/dynamic`（顶栏 `HEADER_ACTIONS`），不再走占位页。
  // ★ `upload`（创作中心）已于 2026-10-28 交付（`creator.html` + `/creator`）⇒ 同样移除；
  //   真链接是 `CREATOR_HREF`，不再走占位页。
  admin: {
    key: 'admin',
    label: '后台',
  },
})

export const FEATURES: Readonly<Record<string, FeatureInfo>> = registry

export function resolveFeature(key: string | null | undefined): FeatureInfo | null {
  if (!key) return null
  return FEATURES[key] ?? null
}

export function featureUrl(key: string): string {
  return `/placeholder/${key}`
}

/** 创作中心（投稿页）的真实落点；跨应用整页跳转，不走占位路由。 */
export const CREATOR_HREF = '/creator'

/** 顶栏导航：首页 + 灰态占位项 */
export const HEADER_NAV: ReadonlyArray<{ label: string; href: string; placeholder: boolean }> = [
  { label: '首页', href: '/', placeholder: false },
  ...['bangumi', 'live', 'game-center', 'mall', 'manga', 'esports', 'classroom'].map((key) => ({
    label: FEATURES[key]?.label ?? key,
    href: featureUrl(key),
    placeholder: true,
  })),
]

/**
 * 顶栏右侧图标簇：`收藏` / `历史`（2026-10-26）、`动态`（2026-10-27）、
 * `创作中心`（2026-10-28）已是真页面；消息仍是**后续窗口**（`pending`，点进占位页）。
 */
export const HEADER_ACTIONS: ReadonlyArray<{
  label: string
  icon: IconName
  href: string
  /** true = 点进 `/placeholder/:feature`（灰态）；false / 缺省 = 真页面 */
  placeholder?: boolean
}> = [
  { label: '消息', icon: 'message', href: featureUrl('message'), placeholder: true },
  { label: '动态', icon: 'dynamic', href: '/dynamic' },
  // 收藏夹的唯一查看入口 = 个人空间收藏 tab（R-34）；`/space/me` 由空间应用解析登录态后
  // replace 成数字 uid。旧 `/favorites` 已退役（404），不再从顶栏进入。
  { label: '收藏', icon: 'star', href: '/space/me?tab=folders' },
  { label: '历史', icon: 'clock', href: '/history' },
  { label: '创作中心', icon: 'dashboard', href: CREATOR_HREF },
]
