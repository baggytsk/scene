import { router } from 'expo-router';
import { useNoticeActions } from '../../../notice/api';
import { NoticeForm } from '../../../notice/NoticeForm';

/** 서비스 공지 쓰기 (서비스 관리자) */
export default function NewNotice() {
  const { publish } = useNoticeActions();
  return (
    <NoticeForm
      onSubmit={async (draft) => {
        const { noticeId } = await publish.mutateAsync(draft);
        return () => router.replace(`/notices/${noticeId}`);
      }}
    />
  );
}
