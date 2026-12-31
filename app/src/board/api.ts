import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '../api/client';
import type { components } from '../api/schema';
import { keys, unwrap } from '../club/api';

export type PostSummary = components['schemas']['PostSummary'];
export type PostDetail = components['schemas']['PostDetail'];
export type PostSchedule = components['schemas']['PostSchedule'];
export type NewPost = components['schemas']['NewPostRequest'];
export type PostEdit = components['schemas']['PostEditRequest'];
export type PostCategory = components['schemas']['PostCategory'];
type PostCategories = components['schemas']['PostCategories'];
export type MyPostType = 'WRITTEN' | 'LIKED' | 'COMMENTED';
export type LikedComment = components['schemas']['LikedComment'];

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
  list: (clubId: string, filter: BoardFilter, q = '') => ['club', clubId, 'board', 'list', filter, q] as const,
  categories: (clubId: string) => ['club', clubId, 'board', 'categories'] as const,
  detail: (clubId: string, postId: string) => ['club', clubId, 'board', 'detail', postId] as const,
  comments: (clubId: string, postId: string) => ['club', clubId, 'board', 'comments', postId] as const,
  schedule: (clubId: string) => ['club', clubId, 'board', 'schedule'] as const,
  mine: ['me', 'posts'] as const,
  likedComments: ['me', 'liked-comments'] as const,
  myComments: (clubId: string) => ['club', clubId, 'board', 'my-comments'] as const,
  activity: ['me', 'club-activity'] as const,
};

/** 최신순 20개씩. 고정 공지(pinned)는 전체 · 공지의 첫 페이지에만 있다. q는 제목 · 본문 찾기(두 글자부터) */
export function usePosts(clubId: string, filter: BoardFilter = 'ALL', enabled = true, q?: string) {
  return useInfiniteQuery({
    queryKey: boardKeys.list(clubId, filter, q),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      unwrap(api.GET('/clubs/{clubId}/posts', { params: { path: { clubId }, query: { ...filterQuery(filter), q: q || undefined, cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    enabled,
  });
}

/** 동아리가 정한 카테고리 (정한 순서). 공지와 일반은 늘 있어 오지 않는다 */
export function usePostCategories(clubId: string, enabled = true) {
  return useQuery({
    queryKey: boardKeys.categories(clubId),
    queryFn: () => unwrap(api.GET('/clubs/{clubId}/post-categories', { params: { path: { clubId } } })),
    enabled,
  });
}

/** 카테고리 만들기 · 이름 바꾸기 · 순서 · 지우기 (동아리 관리 권한). 글에도 이름이 붙어 있어 게시판을 모두 다시 읽는다 */
export function usePostCategoryActions(clubId: string) {
  const client = useQueryClient();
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
  /** 먼저 옮겨 보이고, 실패하면 서버의 순서를 다시 읽는다 */
  const reorder = useMutation({
    mutationFn: (items: PostCategory[]) =>
      unwrap(api.PUT('/clubs/{clubId}/post-categories/order', { params: { path: { clubId } }, body: { categoryIds: items.map((c) => c.categoryId) } })),
    onMutate: async (items) => {
      const queryKey = boardKeys.categories(clubId);
      await client.cancelQueries({ queryKey });
      client.setQueryData<PostCategories>(queryKey, (old) => old && { ...old, items });
    },
    onSettled: () => invalidate(),
  });
  return { save, remove, reorder };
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

/** 지금 부원인 동아리의 글 중 내가 쓴 · 좋아요한 · 댓글 단 글. clubId가 있으면 그 동아리만 */
export function useMyPosts(type: MyPostType, clubId?: string, enabled = true) {
  return useInfiniteQuery({
    enabled,
    queryKey: [...boardKeys.mine, type, clubId ?? ''],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/me/posts', { params: { query: { type, clubId, cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/** 좋아요한 댓글. 게시판 댓글과 행사 댓글을 좋아요한 최신순으로 합쳐 온다. 앞 서버에는 없어 실패하면 화면이 알린다 */
export function useLikedComments(enabled = true) {
  return useInfiniteQuery({
    enabled,
    queryKey: boardKeys.likedComments,
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/me/liked-comments', { params: { query: { cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/** 이 동아리에 단 내 댓글 */
export function useMyComments(clubId: string, enabled: boolean) {
  return useInfiniteQuery({
    enabled,
    queryKey: boardKeys.myComments(clubId),
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => unwrap(api.GET('/clubs/{clubId}/my-comments', { params: { path: { clubId }, query: { cursor: pageParam } } })),
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/** 동아리마다 다가오는 예약 · 내 글 · 내 댓글 수. 앞 서버에는 없어 실패하면 화면이 숨긴다 */
export function useClubActivity(enabled: boolean) {
  return useQuery({
    queryKey: boardKeys.activity,
    queryFn: () => unwrap(api.GET('/me/club-activity')),
    enabled,
    retry: false,
    // 예약과 글이 여러 화면에서 바뀐다: 열 때마다 다시 센다
    refetchOnMount: 'always',
  });
}

/** 게시판 전체 목록에서 본 가장 새 글을 남긴다. 실패해도 조용히 둔다 (다음에 열 때 다시 보낸다) */
export function useMarkBoardSeen(clubId: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (postId: string) => unwrap<unknown>(api.PUT('/clubs/{clubId}/board-seen', { params: { path: { clubId } }, body: { postId } })),
    onSuccess: () => client.invalidateQueries({ queryKey: keys.myClubs }),
  }).mutate;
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
