import { router } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList } from 'react-native';
import { messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useReports, type ReportItem } from '../../../report/api';
import { REASONS, TARGETS } from '../../../report/labels';
import { ago } from '../../../reservation/seoul';
import { ListLoading } from '../../../ui/blocks';
import { Badge, Empty, ErrorState, Header, Loading, Row, Screen, Segmented } from '../../../ui/kit';

const TABS = [
  { value: 'PENDING', label: '대기' },
  { value: 'DONE', label: '처리 완료' },
] as const;

/** S-63 신고 처리 목록 (서비스 관리자). 한 줄이 대상 하나 */
export default function Reports() {
  const me = useMe();
  const admin = !!me.data?.serviceAdmin;
  const [tab, setTab] = useState<'PENDING' | 'DONE'>('PENDING');
  const reports = useReports(tab, admin);

  if (me.isPending) return <Loading />;
  return (
    <Screen>
      <Header title="신고 처리" />
      {!admin ? (
        <Empty title="볼 수 없는 화면이에요" />
      ) : (
        <>
          <Segmented options={TABS} value={tab} onChange={setTab} />
          {reports.isPending ? (
            <ListLoading what="신고를" />
          ) : !reports.data ? (
            <ErrorState message={messageOf(reports.error)} onRetry={() => reports.refetch()} />
          ) : (
            <FlatList
              data={reports.data.pages.flatMap((p) => p.items)}
              keyExtractor={(r) => r.reportId}
              renderItem={({ item }) => <Row title={`${TARGETS[item.targetType]} 신고`} sub={subOf(item)} right={badgeOf(item)} onPress={() => router.push(`/admin/reports/${item.reportId}`)} />}
              onEndReached={() => reports.hasNextPage && !reports.isFetchingNextPage && reports.fetchNextPage()}
              ListEmptyComponent={tab === 'PENDING' ? <Empty title="처리할 신고가 없어요">새 신고가 들어오면 알려드릴게요.</Empty> : <Empty title="처리한 신고가 없어요" />}
              ListFooterComponent={reports.isFetchingNextPage ? <ActivityIndicator /> : undefined}
              refreshing={reports.isRefetching && !reports.isFetchingNextPage}
              onRefresh={() => reports.refetch()}
            />
          )}
        </>
      )}
    </Screen>
  );
}

const subOf = (r: ReportItem) => [REASONS[r.reason], ago(r.handledAt ?? r.createdAt), r.preview.replace(/\s+/g, ' ')].filter(Boolean).join(', ');

function badgeOf(r: ReportItem) {
  if (r.status === 'OPEN') return r.count > 1 ? <Badge label={`${r.count}건`} tone="danger" /> : undefined;
  return <Badge label={r.status === 'RESOLVED' ? '처리함' : '반려'} tone={r.status === 'RESOLVED' ? 'strong' : 'default'} />;
}
