import { useState } from 'react';
import { useIsAdmin } from '../admin/AdminScreen';
import { useReviews, type ReviewItem } from '../event/api';
import { label, monthDay, seoulDate } from '../reservation/seoul';
import { AdminGate } from '../web/AdminGate';
import { Go } from '../web/Go';
import { Empty, Failed, ListLoading } from '../web/parts';

const TABS = [
  { value: 'PENDING', label: '대기' },
  { value: 'DONE', label: '처리함' },
] as const;

/** 웹 행사 검수 목록. 줄을 누르면 행사 상세 아래에 승인 · 반려가 있다 */
export default function AdminReviews() {
  const admin = useIsAdmin();
  const [tab, setTab] = useState<'PENDING' | 'DONE'>('PENDING');
  const reviews = useReviews(tab, admin);
  const items = reviews.data?.pages.flatMap((p) => p.items) ?? [];
  return (
    <AdminGate title="행사 검수" current="/admin/reviews">
      <div className="tabs" role="tablist" aria-label="검수 상태" style={{ marginBottom: 16 }}>
        {TABS.map((t) => (
          <button key={t.value} type="button" role="tab" aria-selected={tab === t.value} onClick={() => setTab(t.value)}>
            {t.label}
            {t.value === 'PENDING' && items.length && tab === 'PENDING' ? <span className="badge waiting">{`${items.length}${reviews.hasNextPage ? '+' : ''}건`}</span> : null}
          </button>
        ))}
      </div>
      {reviews.isPending ? (
        <ListLoading what="검수를" />
      ) : !reviews.data ? (
        <Failed error={reviews.error} onRetry={() => void reviews.refetch()} />
      ) : !items.length ? (
        tab === 'PENDING' ? <Empty icon="review" title="검수할 행사가 없어요">새 행사가 등록되면 알려드릴게요.</Empty> : <Empty icon="review" title="처리한 검수가 없어요" />
      ) : (
        <>
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>행사</th><th>등록과 처리</th><th>상태</th></tr>
              </thead>
              <tbody>
                {items.map((item) => (
                  <tr key={item.reviewId}>
                    <td><Go href={`/events/${item.event.eventId}`}>{item.event.title}</Go></td>
                    <td>{subOf(item)}</td>
                    <td>{badgeOf(item, tab)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className="scroll-hint">표를 옆으로 밀어 볼 수 있어요.</p>
          {reviews.hasNextPage ? (
            <div className="list-foot">
              <button className="secondary" type="button" disabled={reviews.isFetchingNextPage} onClick={() => void reviews.fetchNextPage()}>더보기</button>
            </div>
          ) : null}
        </>
      )}
    </AdminGate>
  );
}

function badgeOf(item: ReviewItem, tab: 'PENDING' | 'DONE') {
  if (item.kind === 'CHANGE') return <span className="badge soft">수정</span>;
  if (item.ended && tab === 'PENDING') return <span className="badge soft">끝남</span>;
  if (item.status === 'REVIEW') return <span className="badge waiting">검수 대기</span>;
  return <span className={`badge ${item.status === 'APPROVED' ? 'dark' : 'soft'}`}>{item.status === 'APPROVED' ? '승인됨' : '반려'}</span>;
}

function subOf(r: ReviewItem): string {
  const host = r.event.host.club?.name ?? r.event.host.nickname ?? '(탈퇴한 회원)';
  if (r.status === 'REVIEW') return `등록 ${host}, ${monthDay(seoulDate(r.submittedAt))}`;
  const result = r.status === 'APPROVED' ? '승인' : `반려${r.rejectReason ? ` (${r.rejectReason})` : ''}`;
  return `${result}, ${r.reviewer?.nickname ?? '(탈퇴한 회원)'}, ${r.reviewedAt ? label(r.reviewedAt) : ''}`;
}
