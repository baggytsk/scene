import { router } from 'expo-router';
import { RefreshControl, ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { useLoans, type Loan } from '../../../../item/api';
import { periodOf } from '../../../../item/codes';
import { personName } from '../../../../reservation/codes';
import { ListLoading } from '../../../../ui/blocks';
import { Empty, ErrorState, Note, Row, Section } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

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
                {rows.map((l) => (
                  <Row
                    key={l.reservationId}
                    title={l.itemName}
                    sub={[periodOf(l), l.borrower && personName(l.borrower), l.memo].filter(Boolean).join(', ')}
                    onPress={() => router.push(`/clubs/${clubId}/items/loans/${l.reservationId}`)}
                  />
                ))}
                {state === 'PENDING' ? <Note>시작일이 끝날 때까지 승인하지 않으면 저절로 거절돼요.</Note> : null}
              </View>
            ) : null;
          })}
        </ScrollView>
      )}
    </ManageScreen>
  );
}
