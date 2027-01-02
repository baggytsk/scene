import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { FlatList, Pressable, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../auth/tokens';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { useMyRecords, useMyReservations, type MineType, type Reservation } from '../../../../reservation/api';
import { END_REASONS, STATUSES } from '../../../../reservation/codes';
import { rangeLabel } from '../../../../reservation/seoul';
import { Finished, ListLoading } from '../../../../ui/blocks';
import { Badge, Button, ChipGroup, ErrorState, Header, Loading, Note, Row, Screen, Section, Text, goBackOr } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';
import { Pull } from '../../../../ui/Pull';

const TABS = [
  { value: 'UPCOMING', label: '다가오는' },
  { value: 'PAST', label: '지난' },
  { value: 'ENDED', label: '거절, 취소' },
] as const;

type Item = { reservation: Reservation; resourceName: string };

/** S-35C 이 동아리의 내 예약 (내가 담당하거나 함께 쓰는 것). 지난 것과 거절 · 취소는 90일 */
export default function MyReservations() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const [tab, setTab] = useState<MineType>('UPCOMING');
  const table = isWeb && useWindowDimensions().width > 1023;
  const all = useMyReservations(!!me.data);
  const upcoming = useMyRecords(clubId, 'UPCOMING', !!me.data);
  const past = useMyRecords(clubId, 'PAST', !!me.data && tab === 'PAST');
  const ended = useMyRecords(clubId, 'ENDED', !!me.data && tab === 'ENDED');
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;

  // 앞 서버에는 동아리별 목록이 없다: 모든 동아리의 다가오는 예약에서 고른다
  const fallback = upcoming.isError;
  const list = tab === 'PAST' ? past : tab === 'ENDED' ? ended : fallback ? all : upcoming;
  const here = (u: { club: { clubId: string } }) => u.club.clubId === clubId;
  const items: Item[] = tab === 'UPCOMING' && fallback ? (all.data?.items ?? []).filter(here) : ((tab === 'PAST' ? past : tab === 'ENDED' ? ended : upcoming).data?.items ?? []);
  const toWrite = tab === 'UPCOMING' ? (all.data?.returnsToWrite ?? []).filter(here) : [];
  const back = () => goBackOr(`/clubs/${clubId}/reservations`);
  const refresh = () => Promise.all([list.refetch(), all.refetch()]);

  return (
    <Screen footer={tab === 'ENDED' && items.length ? <Button label="시간표에서 다시 신청하기" onPress={back} /> : undefined}>
      <Header title="내 예약" onBack={back} />
      {fallback && all.data ? null : <ChipGroup options={TABS} selected={[tab]} onPick={setTab} />}
      {list.isPending ? (
        <ListLoading what="예약을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(u) => u.reservation.reservationId}
          renderItem={({ item }) => <MineRow clubId={clubId} item={item} table={table} />}
          ListHeaderComponent={
            toWrite.length ? (
              <View>
                <Section title="사용 후 기록을 남길 예약" />
                {toWrite.map(({ reservation: r, resourceName }) => (
                  <Row
                    key={r.reservationId}
                    title={[resourceName, r.memo].filter(Boolean).join(', ')}
                    sub={rangeLabel(r.startsAt, r.endsAt)}
                    right={<Badge label="기록하기" />}
                    onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}/return`)}
                  />
                ))}
                <Note>끝난 뒤 24시간 안에 남길 수 있어요.</Note>
                {items.length ? <Section title="다가오는 예약" /> : null}
              </View>
            ) : table && items.length ? (
              <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
                <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>공간, 제목</Text>
                <Text style={[type.captionStrong, { flex: 1.6, minWidth: 0, color: color.sub }]}>시간</Text>
                <Text style={[type.captionStrong, { width: 110, textAlign: 'right', color: color.sub }]}>상태</Text>
              </View>
            ) : undefined
          }
          ListEmptyComponent={
            tab === 'UPCOMING' ? (
              <Finished icon="events" title="다가오는 예약이 없어요" action={<Button label="연습실 예약하기" onPress={back} />}>
                시간표에서 빈 시간을 골라 보세요.
              </Finished>
            ) : (
              <Finished icon="events" title={tab === 'PAST' ? '지난 예약이 없어요' : '거절되거나 취소된 예약이 없어요'}>최근 90일의 예약이 여기에 보여요.</Finished>
            )
          }
          ListFooterComponent={items.length ? <Note>{tab === 'UPCOMING' ? '예약을 누르면 취소할 수 있어요.' : '최근 90일의 예약만 보여요.'}</Note> : undefined}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshControl={<Pull onRefresh={refresh} />}
        />
      )}
    </Screen>
  );
}

function MineRow({ clubId, item: { reservation: r, resourceName }, table }: { clubId: string; item: Item; table?: boolean }) {
  const why = r.rejectReason ? `거절 사유: ${r.rejectReason}` : r.endReason && END_REASONS[r.endReason];
  if (table) {
    return (
      <Pressable accessibilityRole="button" accessibilityLabel={`${resourceName}, ${rangeLabel(r.startsAt, r.endsAt)}`} onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line }, pressed && { opacity: 0.7 }]}>
        <Text style={[type.bodyStrong, { flex: 1.2, minWidth: 0 }]} numberOfLines={1}>{[resourceName, r.memo].filter(Boolean).join(', ')}</Text>
        <Text style={[type.caption, { flex: 1.6, minWidth: 0, color: color.sub }]} numberOfLines={2}>{[rangeLabel(r.startsAt, r.endsAt), why].filter(Boolean).join(', ')}</Text>
        <View style={{ width: 110, alignItems: 'flex-end' }}>{r.status === 'CONFIRMED' ? <Badge label="예약 확정" tone="applied" /> : <Badge label={STATUSES[r.status]} />}</View>
      </Pressable>
    );
  }
  return (
    <Row
      plain
      lines={2}
      title={[resourceName, r.memo].filter(Boolean).join(', ')}
      subLines={4}
      sub={[rangeLabel(r.startsAt, r.endsAt), why].filter(Boolean).join('\n')}
      right={r.status === 'CONFIRMED' ? <Badge label="예약 확정" tone="applied" /> : <Badge label={STATUSES[r.status]} />}
      onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
    />
  );
}
