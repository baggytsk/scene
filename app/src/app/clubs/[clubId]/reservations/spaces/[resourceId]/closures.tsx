import { router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../../club/manage';
import { useBlocks, useDeleteBlock, useEndMaintenance, useResources, type Reservation } from '../../../../../../reservation/api';
import { maintenanceState } from '../../../../../../reservation/codes';
import { label, monthDay, rangeLabel } from '../../../../../../reservation/seoul';
import { ListLoading, MenuRow } from '../../../../../../ui/blocks';
import { Badge, Empty, ErrorText, Loading, Note, Row, Section, Title, confirm } from '../../../../../../ui/kit';
import { space } from '../../../../../../ui/tokens';

/** 시작 전이면 언제부터인지도 */
const startOf = (startsAt: string) => (Date.parse(startsAt) > Date.now() ? `${label(startsAt)}부터 ` : '');

/** 공간 하나의 점검과 앞으로의 차단: 보고, 켜고, 푼다 */
export default function Closures() {
  const { resourceId } = useLocalSearchParams<{ resourceId: string }>();
  const { clubId, club, perms } = useManaged();
  const resources = useResources(clubId);
  const blocks = useBlocks(clubId, resourceId, perms.has('RESERVATION_APPROVE'));
  const unblock = useDeleteBlock(clubId);
  const end = useEndMaintenance(clubId, resourceId);
  const resource = resources.data?.items?.find((r) => r.resourceId === resourceId);
  // 앞 서버에는 차단 목록이 없다: 그때만 묶음을 숨기고, 읽지 못한 것은 알린다
  const noList = blocks.error instanceof ApiError && (blocks.error.problem.status === 404 || blocks.error.problem.status === 405);
  const error = resources.error ?? unblock.error ?? end.error;
  const base = `/clubs/${clubId}/reservations/spaces/${resourceId}` as const;

  const doUnblock = async (r: Reservation) => {
    if (await confirm('차단을 풀까요?', rangeLabel(r.startsAt, r.endsAt), '풀기')) unblock.mutate({ resourceId, reservationId: r.reservationId });
  };
  const doEnd = async () => {
    if (await confirm('점검을 끝낼까요?', '바로 예약할 수 있게 돼요. 점검을 켤 때 취소된 예약은 돌아오지 않아요.', '점검 끝내기')) end.mutate();
  };

  const now = resource?.maintenance;
  return (
    <ManageScreen form title="점검, 차단" club={club} need="RESERVATION_APPROVE">
      {resources.isPending ? <Loading /> : null}
      {resources.data && !resource ? <Empty title="볼 수 없는 공간이에요">지워진 공간일 수 있어요.</Empty> : null}
      {resource ? (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <Title>{resource.name}</Title>
          {resource.openHour === undefined ? null : (
            <View>
              <Section title="점검" />
              {now ? (
                <>
                  <Row title={now.reason} sub={`${startOf(now.startsAt)}${monthDay(now.endsOn)}까지`} right={<Badge label={maintenanceState(now)} tone="strong" />} />
                  <MenuRow icon="post" title="이유, 날짜 고치기" onPress={() => router.push(`${base}/maintenance`)} />
                  <MenuRow last icon="check" title="점검 끝내기" onPress={() => !end.isPending && void doEnd()} />
                </>
              ) : (
                <>
                  <Note>점검을 켜면 끝나는 날까지 예약할 수 없고, 이유가 시간표에 보여요.</Note>
                  <MenuRow last icon="lock" title="점검 켜기" onPress={() => router.push(`${base}/maintenance`)} />
                </>
              )}
            </View>
          )}
          {noList ? null : (
            <View>
              <Section title="차단한 시간" />
              {blocks.isPending ? <ListLoading what="차단을" /> : null}
              {blocks.isError ? <MenuRow last icon="alert" title="차단한 시간을 불러오지 못했어요" sub="눌러서 다시 시도하기" onPress={() => void blocks.refetch()} /> : null}
              {blocks.data?.items.map((r) => (
                <Row key={r.reservationId} title={rangeLabel(r.startsAt, r.endsAt)} sub={r.memo} right={<Badge label="풀기" />} onPress={() => void doUnblock(r)} />
              ))}
              {blocks.data && !blocks.data.items.length ? <Note>앞으로 차단한 시간이 없어요.</Note> : null}
            </View>
          )}
          <View>
            <MenuRow last icon="plus" title="시간 차단 추가하기" sub="여러 날을 이어서 막을 수도 있어요" onPress={() => router.push(`${base}/block`)} />
          </View>
          <ErrorText>{error ? messageOf(error) : undefined}</ErrorText>
        </ScrollView>
      ) : null}
    </ManageScreen>
  );
}
