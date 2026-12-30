import type { ReactNode } from 'react';
import { useMe } from '../auth/session';
import { Go } from './Go';
import { Page } from './Page';
import { Empty, Failed, ListLoading } from './parts';

const NAV = [
  { href: '/admin', label: '관리자 홈' },
  { href: '/admin/reviews', label: '행사 검수' },
  { href: '/admin/reports', label: '신고 처리' },
  { href: '/admin/notices/new', label: '서비스 공지' },
  { href: '/admin/metrics', label: '서비스 지표' },
  { href: '/admin/import', label: '행사 일괄 등록' },
  { href: '/admin/owner-recovery', label: '동아리 소유자 바꾸기' },
  { href: '/admin/admins', label: '서비스 관리자' },
];

/** 웹 서비스 관리자 틀. 관리자가 아니면 내용을 그리지 않는다 (서버도 막는다) */
export function AdminGate({ title, current, children }: { title: string; current: string; children: ReactNode }) {
  const me = useMe();
  if (me.isPending) {
    return (
      <Page title={title}>
        <ListLoading what="관리자 화면을" />
      </Page>
    );
  }
  if (!me.data?.serviceAdmin) {
    return (
      <Page title={title}>
        <div className="narrow">
          {!me.data && me.isError ? (
            <Failed error={me.error} onRetry={() => void me.refetch()} />
          ) : (
            <Empty icon="shield" title="볼 수 없는 화면이에요" />
          )}
        </div>
      </Page>
    );
  }
  return (
    <Page title={title}>
      <div className="settings-layout">
        <aside className="settings-side">
          <div className="club-side-head">
            <h2>관리자</h2>
            <p>서비스 운영</p>
          </div>
          <nav className="side-nav" aria-label="관리자 메뉴">
            {NAV.map((n) => (
              <Go key={n.href} href={n.href} aria-current={n.href === current ? 'page' : undefined}>
                {n.label}
              </Go>
            ))}
          </nav>
        </aside>
        <div className="settings-main">
          <div className="page-head">
            <h1>{title}</h1>
          </div>
          {children}
        </div>
      </div>
    </Page>
  );
}
