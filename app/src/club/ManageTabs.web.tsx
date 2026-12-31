import { usePathname } from 'expo-router';
import { usePendingReservations } from '../reservation/api';
import { Go } from '../web/Go';
import { useCurrentInView } from '../web/useCurrentInView';
import { myPermissions, useApplicants, useClub } from './api';

/** 관리 화면 위의 업무 탭. 권한 있는 업무만 보이고, 개수도 볼 수 있는 것만 센다 */
export function ManageTabs({ clubId }: { clubId: string }) {
  const path = usePathname();
  const perms = myPermissions(useClub(clubId).data);
  const members = perms.has('MEMBER_MANAGE');
  const approver = perms.has('RESERVATION_APPROVE');
  const applicants = useApplicants(clubId, members).data?.items?.length;
  const waiting = usePendingReservations(clubId, approver).data?.items?.length;
  const base = `/clubs/${clubId}`;
  // also: 탭에 없는 하위 화면. 그 일이 속한 탭을 고른 것으로 보인다
  const tabs: { show: boolean; label: string; path: string; also?: string[]; count?: number }[] = [
    { show: true, label: '관리 홈', path: '/manage', also: ['/manage/history', '/manage/events', '/manage/transfer', '/manage/delete', '/manage/categories'] },
    { show: members, label: '가입 신청', path: '/manage/applications', also: ['/manage/join', '/manage/questions'], count: applicants },
    { show: approver, label: '예약 승인', path: '/reservations/requests', also: ['/reservations/returns', '/reservations/recurring'], count: waiting },
    { show: true, label: '부원', path: '/members', also: ['/manage/member', '/manage/members', '/manage/past'] },
    { show: members, label: '역할과 권한', path: '/manage/roles' },
    { show: perms.has('RESOURCE_MANAGE'), label: '공간', path: '/manage/spaces', also: ['/reservations/spaces'] },
    { show: perms.has('ITEM_MANAGE'), label: '물품', path: '/manage/items', also: ['/manage/loans'] },
    { show: perms.has('CLUB_MANAGE'), label: '동아리 정보', path: '/manage/profile', also: ['/manage/name', '/manage/recruiting'] },
  ];
  const under = (p: string) => path === base + p || path.startsWith(`${base}${p}/`);
  const on = (t: (typeof tabs)[number]) => (t.path === '/manage' ? path === base + t.path : under(t.path)) || !!t.also?.some(under);
  const shown = tabs.filter((t) => t.show);
  const nav = useCurrentInView(`${path}/${shown.map((t) => t.count ?? '').join()}`);
  return (
    <nav ref={nav} className="tabs" aria-label="관리 업무" style={{ flex: 'none' }}>
      {shown.map((t) => (
        <Go key={t.path} style={{ flex: 'none' }} href={base + t.path} aria-current={on(t) ? 'page' : undefined}>
          {t.count ? `${t.label} ${t.count}` : t.label}
        </Go>
      ))}
    </nav>
  );
}
