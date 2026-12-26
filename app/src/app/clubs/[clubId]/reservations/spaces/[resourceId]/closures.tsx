import { router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../../club/manage';
import { useBlocks, useDeleteBlock, useEndMaintenance, useResources, type Reservation } from '../../../../../../reservation/api';
import { maintenanceState } from '../../../../../../reservation/codes';
import { label, monthDay, rangeLabel } from '../../../../../../reservation/seoul';
import { ListLoading } from '../../../../../../ui/blocks';
import { Badge, Button, Empty, ErrorText, InfoRow, Loading, Note, Row, Section, Title, confirm } from '../../../../../../ui/kit';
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
    <ManageScreen title="점검, 차단" club={club} need="RESERVATION_APPROVE">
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
                  <InfoRow label="이유, 날짜 고치기" onPress={() => router.push(`${base}/maintenance`)} />
                  <InfoRow label="점검 끝내기" onPress={() => !end.isPending && void doEnd()} />
                </>
              ) : (
                <>
                  <Note>점검을 켜면 끝나는 날까지 예약할 수 없고, 이유가 시간표에 보여요.</Note>
                  <InfoRow label="점검 켜기" onPress={() => router.push(`${base}/maintenance`)} />
                </>
              )}
            </View>
          )}
          {blocks.isError ? null : (
            <View>
              <Section title="차단한 시간" />
              {blocks.isPending ? <ListLoading what="차단을" /> : null}
              {blocks.data?.items.map((r) => (
                <Row key={r.reservationId} title={rangeLabel(r.startsAt, r.endsAt)} sub={r.memo} right={<Badge label="풀기" />} onPress={() => void doUnblock(r)} />
              ))}
              {blocks.data && !blocks.data.items.length ? <Note>앞으로 차단한 시간이 없어요.</Note> : null}
            </View>
          )}
          <ErrorText>{error ? messageOf(error) : undefined}</ErrorText>
          <Button variant="secondary" label="시간 차단하기" onPress={() => router.push(`${base}/block`)} />
        </ScrollView>
      ) : null}
    </ManageScreen>
  );
}
