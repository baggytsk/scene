import { usePathname } from 'expo-router';
import { useEffect, useState, type ReactNode } from 'react';
import { useItems } from '../item/api';
import { usePendingReservations } from '../reservation/api';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import { canManage, myPermissions, useApplicants, useClub } from './api';
export type ClubSection = 'home' | 'reservations' | 'board' | 'members' | 'activity' | 'items' | 'manage';

type Item = { section: ClubSection; label: string; icon: 'home' | 'events' | 'post' | 'club' | 'my' | 'item' | 'shield'; href: string; badge?: number };

/**
 * 동아리 내부 웹 틀: 왼쪽 서브 사이드바와 넓은 본문.
 * 메뉴 순서는 홈, 연습실 예약, 게시판, 부원, 내 활동 고정이고 물품은 물품이 있을 때만,
 * 관리는 권한이 있을 때만 따로 떨어져 보인다. 부원이 아니면 사이드바를 그리지 않는다.
 * 좁은 화면에서는 사이드바가 가로 칩 줄이 된다. 모양은 인라인 스타일이라 scene.css를 건드리지 않는다.
 */
export function ClubShell({ clubId, active, children }: { clubId: string; active?: ClubSection; children: ReactNode }) {
  const path = usePathname();
  const club = useClub(clubId);
  const member = club.data?.myMembership?.status === 'ACTIVE';
  const perms = myPermissions(club.data);
  const items = useItems(clubId, !!member).data?.items.length ?? 0;
  const applicants = useApplicants(clubId, perms.has('MEMBER_MANAGE')).data?.items?.length ?? 0;
  const waiting = usePendingReservations(clubId, perms.has('RESERVATION_APPROVE')).data?.items?.length ?? 0;
  const width = useWidth();

  if (!member) return <>{children}</>;

  const here = active ?? sectionOf(path, clubId);
  const base = `/clubs/${clubId}`;
  const menu: Item[] = [
    { section: 'home', label: '홈', icon: 'home', href: `/club?clubId=${clubId}` },
    { section: 'reservations', label: '연습실 예약', icon: 'events', href: `${base}/reservations` },
    { section: 'board', label: '게시판', icon: 'post', href: `${base}/board` },
    { section: 'members', label: '부원', icon: 'club', href: `${base}/members` },
    { section: 'activity', label: '내 활동', icon: 'my', href: `${base}/activity` },
    ...(items ? [{ section: 'items' as const, label: '물품 예약', icon: 'item' as const, href: `${base}/items` }] : []),
  ];
  const manage: Item | undefined = canManage(club.data)
    ? { section: 'manage', label: '관리', icon: 'shield', href: `${base}/manage`, badge: applicants + waiting || undefined }
    : undefined;

  const narrow = width < 768;
  const sideWidth = width < 1024 ? 200 : 240;

  const link = (item: Item) => {
    const on = item.section === here;
    return (
      <Go
        key={item.section}
        href={item.href}
        how="navigate"
        aria-current={on ? 'page' : undefined}
        aria-label={item.badge ? `${item.label}, 승인 대기 중 ${item.badge}건` : undefined}
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: 10,
          minHeight: 44,
          padding: '0 14px',
          borderRadius: 12,
          textDecoration: 'none',
          whiteSpace: 'nowrap',
          fontSize: 15,
          fontWeight: on ? 700 : 600,
          color: on ? 'var(--ink)' : 'var(--body)',
          background: on ? 'var(--surface)' : 'transparent',
          boxShadow: on ? 'inset 0 0 0 1px var(--ink)' : undefined,
          flex: narrow ? 'none' : undefined,
        }}
      >
        <Icon name={item.icon} size={18} />
        <span style={{ flex: narrow ? undefined : 1 }}>{item.label}</span>
        {item.badge ? (
          <span
            aria-hidden
            style={{
              minWidth: 20,
              height: 20,
              padding: '0 6px',
              borderRadius: 999,
              background: 'var(--ink)',
              color: 'var(--on-ink)',
              fontSize: 12,
              fontWeight: 700,
              lineHeight: '20px',
              textAlign: 'center',
            }}
          >
            {item.badge > 99 ? '99+' : item.badge}
          </span>
        ) : null}
      </Go>
    );
  };

  return (
    <div
      className="sw"
      style={{
        flex: 1,
        minHeight: 0,
        display: 'flex',
        flexDirection: narrow ? 'column' : 'row',
        width: '100%',
        maxWidth: 1180,
        margin: '0 auto',
        padding: narrow ? '0 16px' : '0 24px',
        gap: narrow ? 8 : 32,
        alignItems: 'stretch',
      }}
    >
      <nav
        aria-label="동아리 메뉴"
        style={
          narrow
            ? { display: 'flex', gap: 8, overflowX: 'auto', padding: '12px 0 4px', flex: 'none' }
            : {
                width: sideWidth,
                flex: `0 0 ${sideWidth}px`,
                alignSelf: 'flex-start',
                position: 'sticky',
                top: 24,
                display: 'flex',
                flexDirection: 'column',
                gap: 4,
                paddingTop: 28,
                maxHeight: 'calc(100dvh - 112px)',
                overflowY: 'auto',
              }
        }
      >
        {narrow ? null : (
          <div style={{ display: 'flex', alignItems: 'center', gap: 12, padding: '0 14px 16px' }}>
            {club.data?.coverPhoto?.thumbUrl ? (
              <img src={club.data.coverPhoto.thumbUrl} alt="" style={{ width: 44, height: 44, borderRadius: '50%', objectFit: 'cover', flex: 'none' }} />
            ) : (
              <span
                aria-hidden
                style={{
                  width: 44,
                  height: 44,
                  borderRadius: '50%',
                  flex: 'none',
                  display: 'grid',
                  placeItems: 'center',
                  background: 'var(--ink)',
                  color: 'var(--on-ink)',
                  fontWeight: 700,
                }}
              >
                {[...(club.data?.name ?? '')][0]}
              </span>
            )}
            <span style={{ minWidth: 0 }}>
              <b style={{ display: 'block', fontSize: 16, lineHeight: 1.35, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>{club.data?.name}</b>
              <span style={{ display: 'block', color: 'var(--muted)', fontSize: 13 }}>{club.data ? `부원 ${club.data.memberCount}명` : ''}</span>
            </span>
          </div>
        )}
        {menu.map(link)}
        {manage ? (
          <>
            {narrow ? null : <div aria-hidden style={{ borderTop: '1px solid var(--line)', margin: '12px 14px' }} />}
            {link(manage)}
          </>
        ) : null}
      </nav>
      <div style={{ flex: 1, minWidth: 0, minHeight: 0, display: 'flex', flexDirection: 'column' }}>{children}</div>
    </div>
  );
}

function sectionOf(path: string, clubId: string): ClubSection {
  if (path === '/club') return 'home';
  const rest = path.startsWith(`/clubs/${clubId}/`) ? path.slice(clubId.length + 8) : '';
  if (rest.startsWith('reservations')) return 'reservations';
  if (rest.startsWith('board')) return 'board';
  if (rest.startsWith('members') || rest.startsWith('member/')) return 'members';
  if (rest.startsWith('activity') || rest === 'me') return 'activity';
  if (rest.startsWith('items')) return 'items';
  if (rest.startsWith('manage')) return 'manage';
  return 'home';
}

function useWidth(): number {
  const [width, setWidth] = useState(() => (typeof window === 'undefined' ? 1180 : window.innerWidth));
  useEffect(() => {
    const on = () => setWidth(window.innerWidth);
    window.addEventListener('resize', on);
    return () => window.removeEventListener('resize', on);
  }, []);
  return width;
}

