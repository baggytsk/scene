import { router } from 'expo-router';
import { Pressable, RefreshControl, ScrollView, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../auth/tokens';
import { messageOf } from '../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { useLoans, type Loan } from '../../../../item/api';
import { periodOf } from '../../../../item/codes';
import { personName } from '../../../../reservation/codes';
import { ListLoading } from '../../../../ui/blocks';
import { Empty, ErrorState, Note, Row, Section, Text } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';

const GROUPS = [
  { state: 'PENDING', title: '승인 대기' },
  { state: 'OVERDUE', title: '반납 늦음' },
  { state: 'OUT', title: '대여 중' },
] as const satisfies { state: Loan['state']; title: string }[];

/** 물품 대여: 승인 대기 · 반납 늦음 · 대여 중. 승인 · 거절 · 반납 처리는 상세에서 */
export default function ManageLoans() {
  const { clubId, club, perms } = useManaged();
  const list = useLoans(clubId, perms.has('RESERVATION_APPROVE'));
  const loans = list.data?.items ?? [];
  const table = isWeb && useWindowDimensions().width > 1023;

  return (
    <ManageScreen title="물품 대여" club={club} need="RESERVATION_APPROVE">
      {list.isPending ? (
        <ListLoading what="대여를" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <ScrollView
          contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}
          refreshControl={<RefreshControl refreshing={list.isRefetching} onRefresh={() => void list.refetch()} />}
        >
          {loans.length ? null : <Empty title="지금 빌려 간 물품이 없어요">새 신청이 오면 알림으로 알려드려요.</Empty>}
          {GROUPS.map(({ state, title }) => {
            const rows = loans.filter((l) => l.state === state);
            return rows.length ? (
              <View key={state}>
                <Section title={`${title} ${rows.length}건`} />
                {table ? (
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
                    <Text style={[type.captionStrong, { flex: 1.2, minWidth: 0, color: color.sub }]}>물품</Text>
                    <Text style={[type.captionStrong, { flex: 1.4, minWidth: 0, color: color.sub }]}>기간</Text>
                    <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>빌리는 사람</Text>
                    <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>목적</Text>
                    <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.sub }]}>상세</Text>
                  </View>
                ) : null}
                {rows.map((l) =>
                  table ? (
                    <Pressable key={l.reservationId} accessibilityRole="button" accessibilityLabel={l.itemName} onPress={() => router.push(`/clubs/${clubId}/items/loans/${l.reservationId}`)} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm, borderBottomWidth: 1, borderBottomColor: color.line }, pressed && { opacity: 0.7 }]}>
                      <Text style={[type.bodyStrong, { flex: 1.2, minWidth: 0 }]} numberOfLines={1}>{l.itemName}</Text>
                      <Text style={[type.caption, { flex: 1.4, minWidth: 0, color: color.sub }]} numberOfLines={1}>{periodOf(l)}</Text>
                      <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{l.borrower ? personName(l.borrower) : ''}</Text>
                      <Text style={[type.caption, { flex: 1, minWidth: 0, color: color.sub }]} numberOfLines={1}>{l.memo ?? ''}</Text>
                      <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.subStrong }]}>상세 보기</Text>
                    </Pressable>
                  ) : (
                    <Row
                      key={l.reservationId}
                      title={l.itemName}
                      sub={[periodOf(l), l.borrower && personName(l.borrower), l.memo].filter(Boolean).join(', ')}
                      onPress={() => router.push(`/clubs/${clubId}/items/loans/${l.reservationId}`)}
                    />
                  ),
                )}
                {state === 'PENDING' ? <Note>시작일이 끝날 때까지 승인하지 않으면 저절로 거절돼요.</Note> : null}
              </View>
            ) : null;
          })}
        </ScrollView>
      )}
    </ManageScreen>
  );
}
