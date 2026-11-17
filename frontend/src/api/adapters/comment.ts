import type { components } from '../../types/api'
import type { CommentPageVM, CommentRepliesVM, CommentVM, CurrentUserVM } from '../../types/ui'
import { serverNow } from '../serverClock'
import { formatCommentTime } from './format'
import { optionalSpaceHref } from './links'

/**
 * 评论（`CommentVO` / 楼中楼）→ 页面视图模型。
 *
 * <h2>两处显式降级（GAP 台账）</h2>
 * <ol>
 *   <li><b>头像</b>：`R-37` 起随评论响应内联（`avatarUrl`），本适配器直接透传；
 *       `null` 时由 `UserAvatar` 按 userId 回落默认。**不再**走 `GET /users/avatars` 二次批量。</li>
 *   <li><b>时间可能缺失</b>：`createTime` 自 GAP-12 起由后端返回，但有两个空值来源 ——
 *       存量 Redis 元素（key 无版本前缀，且读命中会续期；本项目 Redis 每次起服务为空
 *       ⇒ 已按 `I-32` 核销，保留为防御）与脏数据。
 *       缺失 ⇒ 空串，渲染层**不显示**（不写"刚刚"顶上：那是编数字的变体）。</li>
 * </ol>
 *
 * <h2>★ 楼中楼的 children 运行时是 `CommentVO`，不是 `CommentCacheDTO`</h2>
 * spec 把 `CommentVO.children` 声明成 `CommentCacheDTO`（少了 `isLiked` 等字段），
 * 但服务端 `convertToCommentVO` 递归转换后**带 `isLiked`**（`CommentService` 逐字段拷贝）。
 * 生成类型在这里会撒谎 ⇒ 按 `CommentVO` 读（有实测响应为据），而不是当成没有点赞态的 DTO。
 */
export function toComment(
  node: components['schemas']['CommentVO'],
  viewerId: number | null,
  now: Date = serverNow(),
): CommentVM {
  const authorId = node.userId ?? 0
  const name = node.username?.trim() || '匿名用户'
  const children = (node.children ?? []) as components['schemas']['CommentVO'][]
  return {
    id: node.commentId ?? 0,
    parentId: node.parentId ?? null,
    authorId,
    authorName: name,
    // R-38：作者名 / 头像跳个人空间；userId 缺失（0）⇒ null，渲染层退化成纯文本
    authorHref: optionalSpaceHref(authorId),
    initial: (Array.from(name)[0] ?? 'U').toUpperCase(),
    avatarUrl: node.avatarUrl?.trim() || null,
    content: node.content?.trim() ?? '',
    likeCount: typeof node.likeCount === 'number' ? node.likeCount : 0,
    liked: node.isLiked === true,
    // replyCount 是**该主楼下的回复总数**，children 只是前 K=2 条预览
    replyCount: typeof node.replyCount === 'number' ? node.replyCount : 0,
    replies: children.map((child) => toComment(child, viewerId, now)),
    replyToName: node.replyToUsername?.trim() || null,
    // R-38：只有后端给了 replyToUserId 才可跳；回复主楼（null）时本来就不渲染 @ 前缀
    replyToHref: optionalSpaceHref(node.replyToUserId),
    canDelete: viewerId !== null && authorId === viewerId,
    timeText: formatCommentTime(node.createTime, now),
  }
}

/** `PageResult<CommentVO>` → 评论分页（Page；`total` = **主楼条数**）。 */
export function toCommentPage(
  result: components['schemas']['PageResultCommentVO'] | undefined,
  viewerId: number | null,
  now: Date = serverNow(),
): CommentPageVM {
  const list = result?.list ?? []
  return {
    items: list.map((item) => toComment(item, viewerId, now)),
    total: result?.total ?? 0,
    page: result?.page ?? 1,
    pageSize: result?.pageSize ?? list.length,
    totalPages: result?.totalPages ?? 0,
  }
}

/** `CursorResult<CommentVO>` → 楼中楼一页（游标；`nextCursor === null` ⇒ 到底）。 */
export function toReplyPage(
  result: components['schemas']['CursorResultCommentVO'] | undefined,
  viewerId: number | null,
  now: Date = serverNow(),
): CommentRepliesVM {
  const list = result?.list ?? []
  return {
    items: list.map((item) => toComment(item, viewerId, now)),
    nextCursor: typeof result?.nextCursor === 'number' ? result.nextCursor : null,
    total: result?.total ?? 0,
  }
}

/**
 * 本地刚发布的评论（**id 来自服务端**，其余字段来自当前登录用户与输入框）。
 *
 * <p>为什么可以本地拼而不是回读一遍：`POST /comments` 已经返回 `commentId`，
 * 作者/文本/父级都是我们自己发出去的确定值；回读一页只为拿这些已知字段是白花一次请求。
 *
 * <p>★ 时间文本直接给 `刚刚`：`CommentCreatedVO` 只回 `commentId`，不回传 `createTime`；
 * 而"本机刚提交成功"本身就是"刚刚"，**不依赖任何时钟**。若拿客户端 now 反算，
 * 用户改过系统时间时反而会算出负差值（旧实现就显示成"刚刚"，属于碰巧同形）。
 * 刷新后以服务端 `createTime` 为准。
 */
export function toPublishedComment(input: {
  id: number
  parentId: number | null
  content: string
  viewer: CurrentUserVM | null
  replyToName?: string | null
  /** 被回复者 id（`R-38`）：只有回复楼中楼时才有，主楼 / 回复主楼为 null */
  replyToUserId?: number | null
}): CommentVM {
  const name = input.viewer?.name?.trim() || '我'
  const authorId = input.viewer?.id ?? 0
  return {
    id: input.id,
    parentId: input.parentId,
    authorId,
    authorName: name,
    authorHref: optionalSpaceHref(authorId),
    initial: input.viewer?.initial || (Array.from(name)[0] ?? '我').toUpperCase(),
    avatarUrl: input.viewer?.avatarUrl ?? null,
    content: input.content,
    likeCount: 0,
    liked: false,
    replyCount: 0,
    replies: [],
    replyToName: input.replyToName ?? null,
    replyToHref: optionalSpaceHref(input.replyToUserId),
    canDelete: true,
    timeText: '刚刚',
  }
}
