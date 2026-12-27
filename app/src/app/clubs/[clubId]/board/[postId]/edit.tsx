import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { messageOf } from '../../../../../api/errors';
import { useMe } from '../../../../../auth/session';
import { usePost, usePostActions, usePosts, type PostDetail } from '../../../../../board/api';
import { PostForm } from '../../../../../board/PostForm';
import { useBoard } from '../../../../../board/useBoard';
import { Empty, ErrorState, Header, Loading, Screen, goBackOr } from '../../../../../ui/kit';
import { isGone } from '../../../../../board/labels';

/** S-39 고치기. 작성자만, 종류는 바꾸지 못한다 */
export default function EditPost() {
  const { postId } = useLocalSearchParams<{ postId: string }>();
  const { clubId, blocked, canWrite, canNotice } = useBoard('글 수정');
  const me = useMe();
  const post = usePost(clubId, postId);
  if (blocked) return blocked;
  if (post.isPending || me.isPending) return <Loading />;
  const p = post.data;
  const allowed = p && p.author.userId === me.data?.publicId && (p.kind === 'NOTICE' ? canNotice : canWrite);
  if (!p || !allowed) {
    return (
      <Screen>
        <Header title="글 수정" />
        {p || isGone(post.error) ? <Empty title="고칠 수 없는 글이에요" /> : <ErrorState message={messageOf(post.error)} onRetry={() => void post.refetch()} />}
      </Screen>
    );
  }
  return <Edit clubId={clubId} post={p} />;
}

function Edit({ clubId, post }: { clubId: string; post: PostDetail }) {
  const [opened] = useState(post);
  const { update, pin } = usePostActions(clubId, post.postId);
  const notice = opened.kind === 'NOTICE';
  const posts = usePosts(clubId, 'ALL', notice);
  if (notice && posts.isPending) return <Loading />;
  return (
    <PostForm
      clubId={clubId}
      heading={notice ? '공지 수정' : '글 수정'}
      submitLabel="저장하기"
      post={opened}
      pinnedCount={posts.data?.pages[0]?.pinned.length}
      onSubmit={async ({ title, body, pinned, schedule, photoIds, category }) => {
        await update.mutateAsync({ title, body, schedule, photoIds, category });
        // 고정은 주소가 따로라 바꿨을 때만 이어서 보낸다
        if (notice && !!pinned !== opened.pinned) await pin.mutateAsync(!!pinned);
        return () => goBackOr(`/clubs/${clubId}/board/${post.postId}`);
      }}
    />
  );
}
