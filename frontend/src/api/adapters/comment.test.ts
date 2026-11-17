import { describe, expect, it } from 'vitest'
import type { components } from '../../types/api'
import { toComment, toCommentPage, toPublishedComment, toReplyPage } from './comment'

type CommentVO = components['schemas']['CommentVO']
type PageResultCommentVO = components['schemas']['PageResultCommentVO']
type CursorResultCommentVO = components['schemas']['CursorResultCommentVO']

/** 夹具按真实响应形状造：children 运行时是带 isLiked 的 CommentVO（spec 声明的 CommentCacheDTO 是缩水版） */
function comment(fields: Partial<Record<keyof CommentVO, unknown>> = {}): CommentVO {
  return {
    commentId: 14,
    contentId: 65,
    userId: 4,
    username: '五个字神人',
    content: '不是你们网站是交不起网费吗',
    parentId: null,
    createTime: '2026-10-30T13:32:00',
    likeCount: 3,
    isLiked: false,
    replyCount: 3,
    children: [],
    replyToUserId: null,
    replyToUsername: null,
    ...fields,
  } as CommentVO
}

describe('toComment', () => {
  it('基础映射：首字头像、点赞态、楼中楼预览', () => {
    const vm = toComment(
      comment({
        children: [
          { commentId: 32, userId: 11, username: '我需要医疗兵', content: '是这样的', parentId: 14, createTime: '2026-10-30T13:32:00', likeCount: 0, isLiked: true },
        ],
      }),
      4,
      new Date('2026-10-30T14:00:00+08:00'),
    )
    expect(vm.id).toBe(14)
    expect(vm.initial).toBe('五')
    expect(vm.authorHref).toBe('/space/4') // R-38：作者名 / 头像跳空间
    expect(vm.likeCount).toBe(3)
    expect(vm.liked).toBe(false)
    expect(vm.replies).toHaveLength(1)
    expect(vm.replies[0]?.liked).toBe(true) // ★ children 的点赞态是真的（spec 少声明了）
    expect(vm.replies[0]?.parentId).toBe(14)
    expect(vm.replies[0]?.timeText).toBe('28分钟前') // ★ 递归必须把 now 传下去（漏传 ⇒ 用真实时钟 ⇒ 红）
  })

  it('★ R-37：头像随响应内联；缺字段 ⇒ null（由 UserAvatar 按 userId 回落）', () => {
    expect(toComment(comment({ avatarUrl: '/avatars/default-3.svg' }), null).avatarUrl)
      .toBe('/avatars/default-3.svg')
    expect(toComment(comment({ avatarUrl: '' }), null).avatarUrl).toBeNull()
    expect(toComment(comment({ avatarUrl: undefined }), null).avatarUrl).toBeNull()
  })

  it('★ GAP-12 补回后：时间文本按评论口径格式化（不是空串，也不是"刚刚"兜底）', () => {
    // 契约跟随（G8）：后端自 2026-10-31 起返回 createTime，本用例原先断言的"恒空串"作废。
    const now = new Date('2026-10-30T14:00:00+08:00')
    expect(toComment(comment(), null, now).timeText).toBe('28分钟前')
  })

  it('createTime 缺失（存量缓存 / 脏数据）⇒ 空串，渲染层不显示', () => {
    const now = new Date('2026-10-30T14:00:00+08:00')
    expect(toComment(comment({ createTime: null }), null, now).timeText).toBe('')
  })

  it('canDelete 只给自己的评论（匿名一律 false）', () => {
    expect(toComment(comment({ userId: 4 }), 4).canDelete).toBe(true)
    expect(toComment(comment({ userId: 4 }), 5).canDelete).toBe(false)
    expect(toComment(comment({ userId: 4 }), null).canDelete).toBe(false)
  })

  it('楼中楼的「回复 @xxx」来自 replyToUsername；主楼为 null', () => {
    expect(toComment(comment({ parentId: 14, replyToUsername: '哈中王' }), null).replyToName).toBe('哈中王')
    expect(toComment(comment(), null).replyToName).toBeNull()
  })

  it('★ R-38：回复 @xxx 可跳被回复者空间（replyToUserId 有值才拼链接）', () => {
    const vm = toComment(comment({ parentId: 14, replyToUsername: '哈中王', replyToUserId: 6 }), null)
    expect(vm.replyToHref).toBe('/space/6')
    expect(toComment(comment({ parentId: 14, replyToUsername: '哈中王', replyToUserId: null }), null).replyToHref)
      .toBeNull()
  })

  it('★ userId 缺失 / 0 ⇒ 作者链接为 null（不拼 /space/0 死链）', () => {
    expect(toComment(comment({ userId: 0 }), null).authorHref).toBeNull()
    expect(toComment(comment({ userId: undefined }), null).authorHref).toBeNull()
  })

  it('昵称缺失 ⇒ 匿名用户 + U 首字（不渲染空头像）', () => {
    const vm = toComment(comment({ username: undefined }), null)
    expect(vm.authorName).toBe('匿名用户')
    expect(vm.initial).toBe('匿')
  })

  it('replyCount 是回复总数，children 只是前 2 条预览（两者不可互相替代）', () => {
    const vm = toComment(comment({ replyCount: 7, children: [comment({ commentId: 1 })] }), null)
    expect(vm.replyCount).toBe(7)
    expect(vm.replies).toHaveLength(1)
  })
})

describe('toCommentPage', () => {
  it('total 是主楼条数（不是评论总数）', () => {
    const result: PageResultCommentVO = {
      list: [comment(), comment({ commentId: 17 })],
      total: 6,
      page: 1,
      pageSize: 10,
      totalPages: 1,
    }
    const vm = toCommentPage(result, null)
    expect(vm.items).toHaveLength(2)
    expect(vm.total).toBe(6)
    expect(vm.totalPages).toBe(1)
  })

  it('空 / 缺省信封 ⇒ 空页（评论区关闭时后端就回这个）', () => {
    expect(toCommentPage(undefined, null)).toEqual({ items: [], total: 0, page: 1, pageSize: 0, totalPages: 0 })
  })
})

describe('toReplyPage', () => {
  it('游标：nextCursor 为 null ⇒ 到底', () => {
    const result: CursorResultCommentVO = {
      list: [comment({ commentId: 32, parentId: 14 })],
      total: 3,
      pageSize: 10,
      nextCursor: 32,
    }
    const vm = toReplyPage(result, null)
    expect(vm.items).toHaveLength(1)
    expect(vm.nextCursor).toBe(32)
    expect(vm.total).toBe(3)
    expect(toReplyPage({ list: [], total: 3, pageSize: 10 }, null).nextCursor).toBeNull()
  })
})

describe('toPublishedComment', () => {
  it('刚发布的评论：id 来自服务端，作者来自登录态，可删', () => {
    const vm = toPublishedComment({
      id: 501,
      parentId: null,
      content: '好活',
      viewer: {
        id: 233, name: 'frontend_demo', initial: 'F', avatarUrl: null, admin: false, coin: 0,
        signedToday: false, historyRecording: true, spaceHref: '/space/233',
      },
    })
    expect(vm.id).toBe(501)
    expect(vm.authorName).toBe('frontend_demo')
    expect(vm.authorHref).toBe('/space/233')
    expect(vm.initial).toBe('F')
    expect(vm.canDelete).toBe(true)
    expect(vm.likeCount).toBe(0)
    expect(vm.timeText).toBe('刚刚') // 本机刚提交成功就是"刚刚"，不等服务端回传 createTime
  })

  it('回复：带上被 @ 的人与主楼 id', () => {
    const vm = toPublishedComment({
      id: 502,
      parentId: 14,
      content: '同意',
      viewer: null,
      replyToName: '哈中王',
      replyToUserId: 6,
    })
    expect(vm.parentId).toBe(14)
    expect(vm.replyToName).toBe('哈中王')
    expect(vm.replyToHref).toBe('/space/6')
    expect(vm.authorName).toBe('我')
  })
})
