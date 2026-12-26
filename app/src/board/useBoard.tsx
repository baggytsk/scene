import { useLocalSearchParams } from 'expo-router';
import { messageOf } from '../api/errors';
import { myPermissions, useClub } from '../club/api';
import { Empty, ErrorState, Header, Loading, Screen, goBackOr } from '../ui/kit';

/**
 * 게시판 화면들이 함께 쓰는 값: 주소의 동아리 · 내 권한.
 * blocked: 아직 모르거나 부원이 아닐 때 화면 대신 그릴 것 (판정은 서버가 매 요청 다시 한다)
 */
export function useBoard(title: string) {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const club = useClub(clubId);
  const perms = myPermissions(club.data);
  const active = club.data?.myMembership?.status === 'ACTIVE';
  const blocked = club.isPending ? (
    <Loading />
  ) : active ? undefined : (
    <Screen>
      <Header title={title} onBack={() => goBackOr('/club')} />
      {club.data ? <Empty title="동아리 부원만 볼 수 있어요" /> : <ErrorState message={messageOf(club.error)} onRetry={() => void club.refetch()} />}
    </Screen>
  );
  return { clubId, active, blocked, canWrite: perms.has('POST_WRITE'), canNotice: perms.has('NOTICE_MANAGE'), canModerate: perms.has('POST_MANAGE') };
}
