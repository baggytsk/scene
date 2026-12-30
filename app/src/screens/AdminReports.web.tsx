import { useState } from 'react';
import { useIsAdmin } from '../admin/AdminScreen';
import { REASONS, TARGETS } from '../report/labels';
import { useReports, type ReportItem } from '../report/api';
import { ago } from '../reservation/seoul';
import { AdminGate } from '../web/AdminGate';
import { Go } from '../web/Go';
import { Empty, Failed, ListLoading } from '../web/parts';

const TABS = [
  { value: 'PENDING', label: '대기' },
  { value: 'DONE', label: '처리 완료' },
] as const;

/** 웹 신고 처리 목록. 한 줄이 대상 하나 */
export default function AdminReports() {
  const admin = useIsAdmin();
  const [tab, setTab] = useState<'PENDING' | 'DONE'>('PENDING');
  const reports = useReports(tab, admin);
  const items = reports.data?.pages.flatMap((p) => p.items) ?? [];
  return (
    <AdminGate title="신고 처리" current="/admin/reports">
      <div className="tabs" role="tablist" aria-label="신고 상태" style={{ marginBottom: 16 }}>
        {TABS.map((t) => (
          <button key={t.value} type="button" role="tab" aria-selected={tab === t.value} onClick={() => setTab(t.value)}>
            {t.label}
          </button>
        ))}
      </div>
      {reports.isPending ? (
        <ListLoading what="신고를" />
      ) : !reports.data ? (
        <Failed error={reports.error} onRetry={() => void reports.refetch()} />
      ) : !items.length ? (
        tab === 'PENDING' ? <Empty icon="report" title="처리할 신고가 없어요">새 신고가 들어오면 알려드릴게요.</Empty> : <Empty icon="report" title="처리한 신고가 없어요" />
      ) : (
        <>
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>대상</th><th>사유와 내용</th><th>상태</th></tr>
              </thead>
              <tbody>
                {items.map((item) => (
                  <tr key={item.reportId}>
                    <td><Go href={`/admin/reports/${item.reportId}`}>{`${TARGETS[item.targetType]} 신고`}</Go></td>
                    <td>{subOf(item)}</td>
                    <td>{badgeOf(item)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="scroll-hint">표를 옆으로 밀어 볼 수 있어요.</p>
          {reports.hasNextPage ? (
            <div className="list-foot">
              <button className="secondary" type="button" disabled={reports.isFetchingNextPage} onClick={() => void reports.fetchNextPage()}>더보기</button>
            </div>
          ) : null}
        </>
      )}
    </AdminGate>
  );
}

const subOf = (r: ReportItem) => [REASONS[r.reason], ago(r.handledAt ?? r.createdAt), r.preview.replace(/\s+/g, ' ')].filter(Boolean).join(', ');

function badgeOf(r: ReportItem) {
  if (r.status === 'OPEN') return r.count > 1 ? <span className="badge waiting">{`${r.count}건`}</span> : <span className="badge waiting">대기</span>;
  return <span className={`badge ${r.status === 'RESOLVED' ? 'dark' : 'soft'}`}>{r.status === 'RESOLVED' ? '처리함' : '반려'}</span>;
}
