/**
 * 「我的收藏」两块的 api → ui 映射（收藏夹 / 稍后再看）。
 *
 * <h2>与 `adapters/space.ts` 的分界</h2>
 * 空间页读的是**别人**的公开面（公开夹 / 公开条目，匿名可达），这里读的是**我**的私有面
 * （含私密夹与稍后再看）—— 数据源与登录要求都不同，所以不复用 `toPublicFolder`。
 *
 * <h2>★ 不假装（都来自后端 VO 的真实缺口）</h2>
 * `FavoriteItemVO` / `WatchLaterItemVO` 仍没有 `durationSeconds` / 发布时间
 * ⇒ 不显示时长与日期（GAP-16）。`R-38` 起两者带 `authorId`，作者名可跳空间；
 * 失效条目后端回 `null`，这里不拼链接。
 */
import type { components } from '../../types/api'
import type { LibraryFolderVM, VideoCardVM } from '../../types/ui'
import { optionalSpaceHref, videoHref } from './links'

/**
 * `FavoriteFolderVO`（我的夹，含私密）→ 收藏浏览器条目。
 *
 * <p>`coverUrl`（`R-33`）是后端**现算**的生效封面：自定义优先，否则夹内最新一条收藏的封面，
 * 取不到就是 `null`（前端灰 TV 占位）。空白串按 `null` 处理，不让 `<img src="">` 打空请求。
 */
export function toMyFolder(folder: components['schemas']['FavoriteFolderVO']): LibraryFolderVM {
  return {
    id: folder.id ?? 0,
    name: folder.name?.trim() || '未命名收藏夹',
    itemCount: typeof folder.itemCount === 'number' ? folder.itemCount : 0,
    coverUrl: folder.coverUrl?.trim() || null,
    // `R-35`：只有我的夹列表带这个字段；缺省 / 脏值按 false，不凭它猜"设过自定义"
    hasCustomCover: folder.hasCustomCover === true,
    isDefault: folder.isDefault === true,
    isPrivate: folder.isPrivate === true,
  }
}

/**
 * `WatchLaterItemVO` → 卡片。
 *
 * <p>与 `toFavoriteItemCard` 同形但**不共用**：两个 VO 的定位键与时间字段不同
 * （`contentId` + `addedTime` vs `id` + `favoriteTime`），硬凑一个只会让两处都别扭
 * （后端 VO 的类注释也明写「刻意不共用 VO」，映射层跟着它走）。
 * <p>`addedTime` 是「加入稍后再看的时间」，**不是发布时间** ⇒ `dateText` 留空。
 */
export function toWatchLaterCard(item: components['schemas']['WatchLaterItemVO']): VideoCardVM {
  return {
    id: item.contentId ?? 0,
    title: item.title?.trim() || '已失效内容',
    href: videoHref(item.contentId),
    coverUrl: item.coverUrl?.trim() || null,
    // 稍后再看只收视频（后端「只能添加视频」）⇒ 不可能出现图文文字卡面
    previewText: null,
    durationText: null,
    authorName: item.authorName?.trim() || (item.invalid === true ? '' : '未知UP主'),
    authorHref: item.invalid === true ? null : optionalSpaceHref(item.authorId),
    dateText: '',
    playCountText: null,
    danmakuText: null,
    isPost: false,
    liked: null,
    invalid: item.invalid === true,
  }
}
