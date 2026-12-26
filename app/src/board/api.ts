import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { unwrap } from '../club/api';

export type PostSummary = components['schemas']['PostSummary'];
export type PostDetail = components['schemas']['PostDetail'];
export type PostSchedule = components['schemas']['PostSchedule'];
export type NewPost = components['schemas']['NewPostRequest'];
export type PostEdit = components['schemas']['PostEditRequest'];
export type PostCategory = components['schemas']['PostCategory'];
export type MyPostType = 'WRITTEN' | 'LIKED' | 'COMMENTED';

/** 목록 거르기: 전체 · 공지 · 일반 · 동아리가 정한 카테고리의 ID */
export type BoardFilter = 'ALL' | 'NOTICE' | 'GENERAL' | (string & {});

function filterQuery(filter: BoardFilter) {
  if (filter === 'ALL') return {};
  if (filter === 'NOTICE') return { kind: 'NOTICE' as const };
  return filter === 'GENERAL' ? { uncategorized: true } : { categoryId: filter };
}

/** 동아리 키 아래에 둔다: 닉네임 · 역할 · 권한이 바뀌면 글쓴이 표시도 같이 다시 읽는다 */
export const boardKeys = {
  all: (clubId: string) => ['club', clubId, 'board'] as const,
  list: (clubId: string, filter: BoardFilter) => ['club', clubId, 'board', 'list', filter] as const,
  categories: (clubId: string) => ['club', clubId, 'board', 'categories'] as const,
  detail: (clubId: string, postId: string) => ['club', clubId, 'board', 'detail', postId] as const,
  comments: (clubId: string, postId: string) => ['club', clubId, 'board', 'comments', postId] as const,
  schedule: (clubId: string) => ['club', clubId, 'board', 'schedule'] as const,
  mine: ['me', 'posts'] as const,
};

/** 최신순 20개씩. 고정 공지(pinned)는 전체 · 공지의 첫 페이지에만 있다 */
export function usePosts(clubId: string, filter: BoardFilter = 'ALL', enabled = true) {
  return useInfiniteQuery({
    queryKey: boardKeys.list(clubId, filter),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      unwrap(api.GET('/clubs/{clubId}/posts', { params: { path: { clubId }, query: { ...filterQuery(filter), cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    enabled,
  });
}

/** 동아리가 정한 카테고리 (만든 순서). 공지와 일반은 늘 있어 오지 않는다 */
export function usePostCategories(clubId: string, enabled = true) {
  return useQuery({
    queryKey: boardKeys.categories(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/post-categories', { params: { path: { clubId } } })),
    enabled,
  });
}

/** 카테고리 만들기 · 이름 바꾸기 · 지우기 (동아리 관리 권한). 글에도 이름이 붙어 있어 게시판을 모두 다시 읽는다 */
export function usePostCategoryActions(clubId: string) {
  const invalidate = useInvalidateBoard(clubId);
  const save = useMutation({
    mutationFn: ({ categoryId, name }: { categoryId?: string; name: string }) =>
      unwrap(
        categoryId
          ? api.PUT('/clubs/{clubId}/post-categories/{categoryId}', { params: { path: { clubId, categoryId } }, body: { name } })
          : api.POST('/clubs/{clubId}/post-categories', { params: { path: { clubId } }, body: { name } }),
      ),
    onSettled: () => invalidate(),
  });
  const remove = useMutation({
    mutationFn: (categoryId: string) => unwrap<unknown>(api.DELETE('/clubs/{clubId}/post-categories/{categoryId}', { params: { path: { clubId, categoryId } } })),
    onSettled: () => invalidate(),
  });
  return { save, remove };
}

export function usePost(clubId: string, postId: string) {
  return useQuery({
    queryKey: boardKeys.detail(clubId, postId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/posts/{postId}', { params: { path: { clubId, postId } } })),
  });
}

/** 아직 안 끝난 공지 일정 (시작순) */
export function useClubSchedule(clubId: string) {
  return useQuery({
    queryKey: boardKeys.schedule(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/schedule', { params: { path: { clubId } } })),
  });
}

/** 지금 부원인 동아리의 글 중 내가 쓴 · 좋아요한 · 댓글 단 글 */
export function useMyPosts(type: MyPostType) {
  return useInfiniteQuery({
    queryKey: [...boardKeys.mine, type],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/me/posts', { params: { query: { type, cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/** 게시판 쓰기 뒤: 이 동아리 게시판과 내 글 활동. gone은 방금 지운 글 (다시 읽으면 404라 뺀다) */
function useInvalidateBoard(clubId: string) {
  const client = useQueryClient();
  return (gone?: string) =>
    Promise.all([
      client.invalidateQueries({ queryKey: boardKeys.all(clubId), predicate: (q) => !gone || q.queryKey[4] !== gone }),
      client.invalidateQueries({ queryKey: boardKeys.mine }),
    ]);
}

export function useCreatePost(clubId: string) {
  const invalidate = useInvalidateBoard(clubId);
  return useMutation({
    mutationFn: (body: NewPost) => unwrap(api.POST('/clubs/{clubId}/posts', { params: { path: { clubId } }, body })),
    onSuccess: () => invalidate(),
  });
}

/** 고치기 · 지우기 · 고정 · 좋아요 */
export function usePostActions(clubId: string, postId: string) {
  const client = useQueryClient();
  const invalidate = useInvalidateBoard(clubId);
  const params = { params: { path: { clubId, postId } } };
  const key = boardKeys.detail(clubId, postId);
  const update = useMutation({
    mutationFn: (body: PostEdit) => unwrap(api.PUT('/clubs/{clubId}/posts/{postId}', { ...params, body })),
    onSuccess: () => invalidate(),
  });
  const remove = useMutation({
    mutationFn: () => unwrap<unknown>(api.DELETE('/clubs/{clubId}/posts/{postId}', params)),
    onSuccess: () => invalidate(postId),
  });
  const pin = useMutation({
    mutationFn: (on: boolean) => unwrap<unknown>(on ? api.PUT('/clubs/{clubId}/posts/{postId}/pin', params) : api.DELETE('/clubs/{clubId}/posts/{postId}/pin', params)),
    onSettled: () => invalidate(),
  });
  /** 먼저 바꾸고 실패하면 되돌린다 */
  const like = useMutation({
    mutationFn: (on: boolean) => unwrap<unknown>(on ? api.PUT('/clubs/{clubId}/posts/{postId}/like', params) : api.DELETE('/clubs/{clubId}/posts/{postId}/like', params)),
    onMutate: async (on) => {
      await client.cancelQueries({ queryKey: key });
      const before = client.getQueryData<PostDetail>(key);
      if (before && before.likedByMe !== on) {
        client.setQueryData<PostDetail>(key, { ...before, likedByMe: on, likeCount: before.likeCount + (on ? 1 : -1) });
      }
      return before;
    },
    onError: (_error, _on, before) => before && client.setQueryData(key, before),
    onSettled: () => invalidate(),
  });
  return { update, remove, pin, like };
}

export function usePostComments(clubId: string, postId: string) {
  return useQuery({
    queryKey: boardKeys.comments(clubId, postId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/posts/{postId}/comments', { params: { path: { clubId, postId } } })),
  });
}

export function usePostCommentActions(clubId: string, postId: string) {
  const client = useQueryClient();
  const invalidate = useInvalidateBoard(clubId);
  const path = { clubId, postId };
  const create = useMutation({
    mutationFn: (body: { body: string; parentId?: string }) => unwrap(api.POST('/clubs/{clubId}/posts/{postId}/comments', { params: { path }, body })),
    onSuccess: () => invalidate(),
  });
  const remove = useMutation({
    mutationFn: (commentId: string) => unwrap<unknown>(api.DELETE('/clubs/{clubId}/posts/{postId}/comments/{commentId}', { params: { path: { ...path, commentId } } })),
    onSettled: () => invalidate(),
  });
  const like = useMutation({
    mutationFn: ({ commentId, on }: { commentId: string; on: boolean }) => {
      const params = { params: { path: { ...path, commentId } } };
      return unwrap<unknown>(
        on ? api.PUT('/clubs/{clubId}/posts/{postId}/comments/{commentId}/like', params) : api.DELETE('/clubs/{clubId}/posts/{postId}/comments/{commentId}/like', params),
      );
    },
    onSettled: () => client.invalidateQueries({ queryKey: boardKeys.comments(clubId, postId) }),
  });
  return { create, remove, like };
}
