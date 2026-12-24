import type { components } from '../api/schema';
import type { CommentItem } from '../comment/CommentList';

/** 서버의 행사 댓글 → 화면이 함께 쓰는 댓글. myId: 로그인한 회원 */
export const eventCommentItem = (c: components['schemas']['EventCommentView'], myId: string | undefined): CommentItem => ({
  commentId: c.commentId,
  body: c.body,
  name: c.author?.nickname,
  authorId: c.author?.userId,
  mine: !!myId && c.author?.userId === myId,
  removable: !!myId && c.author?.userId === myId,
  tag: c.author?.host ? '주최' : undefined,
  createdAt: c.createdAt,
  deleted: c.deleted,
  blocked: c.blocked,
  likeCount: c.likeCount,
  likedByMe: c.likedByMe,
  replies: c.replies.map((r) => eventCommentItem(r, myId)),
});
