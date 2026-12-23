import { router } from 'expo-router';
import { ApiError } from '../../../../api/errors';
import { useCreatePost, usePosts } from '../../../../board/api';
import { PostForm } from '../../../../board/PostForm';
import { useBoard } from '../../../../board/useBoard';
import { Empty, Header, Loading, Screen, notify } from '../../../../ui/kit';

const MAX_PINNED = 3;

/** S-39 글쓰기 */
export default function NewPost() {
  const { clubId, active, blocked, canWrite, canNotice } = useBoard('글쓰기');
  const create = useCreatePost(clubId);
  const posts = usePosts(clubId, false, active);
  if (blocked) return blocked;
  if (!canWrite && !canNotice) {
    return (
      <Screen>
        <Header title="글쓰기" />
        <Empty title="글을 쓸 권한이 없어요" />
      </Screen>
    );
  }
  if (posts.isPending) return <Loading />;
  return (
    <PostForm
      clubId={clubId}
      heading="글쓰기"
      submitLabel="글 올리기"
      canPost={canWrite}
      canNotice={canNotice}
      pinFull={(posts.data?.pages[0]?.pinned.length ?? 0) >= MAX_PINNED}
      onSubmit={async (body) => {
        try {
          const created = await create.mutateAsync(body);
          return () => router.replace(`/clubs/${clubId}/board/${created.postId}`);
        } catch (e) {
          if (!(e instanceof ApiError)) {
            // 응답을 못 받았어도 올라갔을 수 있다. 다시 누르면 두 번 올라간다 (공지면 알림도 두 번)
            notify('올라갔는지 확인하지 못했어요', '다시 올리기 전에 게시판에서 확인해 주세요.');
          }
          throw e;
        }
      }}
    />
  );
}
