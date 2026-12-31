import { usePathname } from 'expo-router';
import { usePendingReservations } from '../reservation/api';
import { Go } from '../web/Go';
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
  const tabs: { show: boolean; label: string; path: string; count?: number }[] = [
    { show: members, label: '가입 신청', path: '/manage/applications', count: applicants },
    { show: approver, label: '예약 승인', path: '/reservations/requests', count: waiting },
    { show: true, label: '부원', path: '/members' },
    { show: members, label: '역할과 권한', path: '/manage/roles' },
    { show: perms.has('RESOURCE_MANAGE'), label: '공간', path: '/manage/spaces' },
    { show: perms.has('ITEM_MANAGE'), label: '물품', path: '/manage/items' },
    { show: perms.has('CLUB_MANAGE'), label: '동아리 정보', path: '/manage/profile' },
  ];
  return (
    <nav className="tabs" aria-label="관리 업무" style={{ flex: 'none' }}>
      {tabs
        .filter((t) => t.show)
        .map((t) => (
          <Go key={t.path} style={{ flex: 'none' }} href={base + t.path} aria-current={path.startsWith(base + t.path) ? 'page' : undefined}>
            {t.count ? `${t.label} ${t.count}` : t.label}
          </Go>
        ))}
    </nav>
  );
}
