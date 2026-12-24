import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { messageOf } from '../../../api/errors';
import { isGone } from '../../../board/labels';
import { useNotice, useNoticeActions, type ServiceNotice } from '../../../notice/api';
import { NoticeForm } from '../../../notice/NoticeForm';
import { Empty, ErrorState, Header, Loading, Screen, goBackOr } from '../../../ui/kit';

/** 서비스 공지 고치기 (서비스 관리자, 일반 공지만) */
export default function EditNotice() {
  const { noticeId } = useLocalSearchParams<{ noticeId: string }>();
  const notice = useNotice(noticeId);
  if (notice.isPending) return <Loading />;
  if (!notice.data || notice.data.important) {
    return (
      <Screen>
        <Header title="공지 수정" />
        {notice.data || isGone(notice.error) ? <Empty title="고칠 수 없는 공지예요" /> : <ErrorState message={messageOf(notice.error)} onRetry={() => void notice.refetch()} />}
      </Screen>
    );
  }
  return <Edit notice={notice.data} />;
}

function Edit({ notice }: { notice: ServiceNotice }) {
  // 고치는 사이 다시 읽혀도 쓰던 글이 바뀌지 않게
  const [opened] = useState(notice);
  const { edit } = useNoticeActions();
  return (
    <NoticeForm
      notice={opened}
      onSubmit={async ({ title, body }) => {
        await edit.mutateAsync({ noticeId: opened.noticeId, title, body });
        return () => goBackOr(`/notices/${opened.noticeId}`);
      }}
    />
  );
}
