import { router, useLocalSearchParams } from 'expo-router';
import { messageOf } from '../../../../api/errors';
import { myPermissions, useClub } from '../../../../club/api';
import { useResources } from '../../../../reservation/api';
import { Timetable } from '../../../../reservation/Timetable';
import { Button, Empty, ErrorState, Header, Loading, Screen } from '../../../../ui/kit';

/** 연습실 예약: 첫 공간의 시간표로 연다 (S-35). 공간은 위의 칩으로 바꾼다 */
export default function Reservations() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const club = useClub(clubId);
  const active = club.data?.myMembership?.status === 'ACTIVE';
  const resources = useResources(active ? clubId : undefined);
  if (club.isPending || (active && resources.isPending)) return <Loading />;

  const first = resources.data?.items?.[0];
  if (first) return <Timetable clubId={clubId} resourceId={first.resourceId} />;
  const failed = club.error ?? resources.error;
  const canAdd = myPermissions(club.data).has('RESOURCE_MANAGE');
  return (
    <Screen>
      <Header title="연습실 시간표" />
      {failed ? (
        <ErrorState message={messageOf(failed)} onRetry={() => void (club.error ? club.refetch() : resources.refetch())} />
      ) : !active ? (
        <Empty title="부원만 볼 수 있어요">동아리에 가입하면 연습실을 예약할 수 있어요.</Empty>
      ) : (
        <Empty title="아직 연습실이 없어요" action={canAdd ? <Button label="연습실 추가하기" onPress={() => router.push(`/clubs/${clubId}/manage/spaces/new`)} /> : undefined}>
          {canAdd ? '연습실을 추가하면 부원이 예약할 수 있어요.' : '운영진이 연습실을 등록하면 예약할 수 있어요.'}
        </Empty>
      )}
    </Screen>
  );
}
