import { router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useReviews, type ReviewItem } from '../../event/api';
import { label, monthDay, seoulDate } from '../../reservation/seoul';
import { Badge, Empty, ErrorState, Header, Loading, Row, Screen, Section, Segmented } from '../../ui/kit';

const TABS = [
  { value: 'PENDING', label: '대기' },
  { value: 'DONE', label: '처리함' },
] as const;

/** S-60 행사 검수 목록 (서비스 관리자). 줄을 누르면 행사 상세 아래에 승인 · 반려가 있다 */
export default function Reviews() {
  const me = useMe();
  const admin = !!me.data?.serviceAdmin;
  const [tab, setTab] = useState<'PENDING' | 'DONE'>('PENDING');
  const reviews = useReviews(tab, admin);

  if (me.isPending) return <Loading />;
  if (!admin) {
    return (
      <Screen>
        <Header title="행사 검수" />
        <Empty>볼 수 없는 화면이에요</Empty>
      </Screen>
    );
  }
  const items = reviews.data?.pages.flatMap((p) => p.items) ?? [];
  return (
    <Screen>
      <Header title="행사 검수" />
      <Segmented options={TABS} value={tab} onChange={setTab} />
      {reviews.isPending ? (
        <Loading />
      ) : !reviews.data ? (
        <ErrorState message={messageOf(reviews.error)} onRetry={() => reviews.refetch()} />
      ) : (
        <FlatList
          data={items}
          ListHeaderComponent={tab === 'PENDING' && items.length ? <Section title={`검수 대기 ${items.length}${reviews.hasNextPage ? '+' : ''}건`} /> : undefined}
          keyExtractor={(r) => r.reviewId}
          renderItem={({ item }) => (
            <Row
              title={item.event.title}
              sub={subOf(item)}
              right={item.kind === 'CHANGE' ? <Badge label="수정" /> : item.ended && tab === 'PENDING' ? <Badge label="끝남" tone="danger" /> : undefined}
              onPress={() => router.push(`/events/${item.event.eventId}`)}
            />
          )}
          onEndReached={() => reviews.hasNextPage && !reviews.isFetchingNextPage && reviews.fetchNextPage()}
          ListEmptyComponent={<Empty>{tab === 'PENDING' ? '검수할 행사가 없어요' : '처리한 검수가 없어요'}</Empty>}
          ListFooterComponent={reviews.isFetchingNextPage ? <ActivityIndicator /> : undefined}
          refreshing={reviews.isRefetching && !reviews.isFetchingNextPage}
          onRefresh={() => reviews.refetch()}
        />
      )}
    </Screen>
  );
}

function subOf(r: ReviewItem): string {
  const host = r.event.host.club?.name ?? r.event.host.nickname ?? '(탈퇴한 회원)';
  if (r.status === 'REVIEW') return `등록 ${host}, ${monthDay(seoulDate(r.submittedAt))}`;
  const result = r.status === 'APPROVED' ? '승인' : `반려${r.rejectReason ? ` (${r.rejectReason})` : ''}`;
  return `${result}, ${r.reviewer?.nickname ?? '(탈퇴한 회원)'}, ${r.reviewedAt ? label(r.reviewedAt) : ''}`;
}
