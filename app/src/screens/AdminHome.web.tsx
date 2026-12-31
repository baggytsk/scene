import { useIsAdmin } from '../admin/AdminScreen';
import { usePendingCounts } from '../admin/pendingCounts';
import { messageOf } from '../api/errors';
import { AdminGate } from '../web/AdminGate';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import type { IconName } from '../ui/kit';

/** 웹 관리자 첫 화면. 기다리는 건수는 0건과 못 읽은 것을 나눈다 */
export default function AdminHome() {
  const waitingQuery = usePendingCounts(useIsAdmin());
  const waiting = waitingQuery.data;
  const count = (n: number | undefined) => (n !== undefined ? `${n}건` : waitingQuery.isError ? '못 읽음' : undefined);
  const row = (icon: IconName, title: string, href: string, value?: string) => (
    <Go key={href + title} className="menu-row" href={href}>
      <Icon name={icon} size={20} />
      <span className="menu-main"><b>{title}</b></span>
      <span className="menu-side">
        {value ? <span className="badge waiting">{value}</span> : null}
        <Icon name="next" size={16} />
      </span>
    </Go>
  );
  return (
    <AdminGate title="관리자" current="/admin">
      <div className="admin-grid">
        <section aria-label="검수">
          <div className="section-head"><h2>검수</h2></div>
          <div className="menu-list">
            {row('review', '행사 검수', '/admin/reviews', count(waiting?.reviews))}
            {row('report', '신고 처리', '/admin/reports', count(waiting?.reports))}
          </div>
          {waitingQuery.isError ? (
            <>
              <p className="err" role="alert">{`기다리는 건수를 불러오지 못했어요. ${messageOf(waitingQuery.error)}`}</p>
              <div className="actions">
                <button className="secondary" type="button" disabled={waitingQuery.isFetching} onClick={() => void waitingQuery.refetch()}>다시 시도</button>
              </div>
            </>
          ) : null}
        </section>
        <section aria-label="운영">
          <div className="section-head"><h2>운영</h2></div>
          <div className="menu-list">
            {row('megaphone', '서비스 공지 쓰기', '/admin/notices/new')}
            {row('list', '서비스 공지 수정과 내리기', '/notifications?tab=notice')}
            {row('landmark', '동아리 소유자 바꾸기', '/admin/owner-recovery')}
            {row('joined', '서비스 관리자', '/admin/admins')}
            {row('chart', '서비스 지표', '/admin/metrics')}
            {row('upload', '행사 일괄 등록', '/admin/import')}
          </div>
        </section>
      </div>
    </AdminGate>
  );
}
