import type { Member, MyClub, RoleItem } from './api';
import { covers } from './api';
import { GENRES, MEMBER_PERMISSIONS, OPERATION_PERMISSIONS, type Permission } from './codes';

/** 역할을 바꾸거나 내보낼 수 없는 까닭. 없으면 할 수 있다 (판정은 서버가 다시 한다) */
export function lockedReason(m: Member, my: { userId?: string; owner: boolean; perms: Set<Permission> }, roles: readonly RoleItem[] | undefined): string | undefined {
  if (m.userId === my.userId) return '나';
  if (m.owner) return '소유자';
  // 매니저의 권한이 응답에 없으면 바꿀 수 있는지 모른다: 모르고 저장하면 있던 권한이 사라진다
  if (m.role.manager && !m.managerPermissions) return '내게 없는 권한을 가진 역할';
  if (my.owner) return undefined;
  const permissions = m.managerPermissions ?? roles?.find((r) => r.roleId === m.role.roleId)?.permissions;
  // 역할 목록을 읽지 못했으면 권한을 모른다: 잠가 둔다
  if (!permissions) return UNKNOWN_ROLE;
  return covers(my.perms, permissions) ? undefined : '내게 없는 권한을 가진 역할';
}
export const UNKNOWN_ROLE = '역할을 확인하지 못했어요';

/** 부원 권한(글쓰기, 예약하기)만 있는 역할. 가입하면 받는 역할로는 이것만 고른다 */
export const memberOnly = (r: Pick<RoleItem, 'staff' | 'permissions'>) => !r.staff && r.permissions.every((p) => MEMBER_PERMISSIONS.includes(p));
export const operating = (permissions: readonly Permission[]) => permissions.some((p) => OPERATION_PERMISSIONS.includes(p));

/** 진짜 소유자 · 운영진으로 보이는 이름. 매니저는 서버도 막는다 (띄어쓰기는 보지 않는다) */
const RESERVED = ['소유자', '회장', '운영진'];
export const reservedName = (name: string) => RESERVED.includes(name.replace(/[\s\p{Z}\p{Cf}]/gu, ''));

export const memberName = (m: Member) => (m.realName ? `${m.nickname} (${m.realName})` : m.nickname);

/** 역할 이름은 마음대로 지을 수 있어, 운영진과 매니저는 그 사실을 먼저 적는다 */
export function roleName(role: { name: string; staff: boolean; manager?: boolean }): string {
  if (role.manager) return `매니저, ${role.name}`;
  if (role.staff) return role.name === '운영진' ? role.name : `운영진, ${role.name}`;
  return role.name.replace(/[\s\p{Cf}]/gu, '') === '운영진' ? '운영진 (부원 역할)' : role.name;
}
/** 내 역할 이름 */
export const roleOf = (club: Pick<MyClub, 'owner' | 'role'>) => (club.owner ? '소유자' : club.role ? roleName(club.role) : '부원');
/** '새 글 3개' · '새 글 99+개'. 없으면(앞 서버 포함) undefined */
export const newPostsText = (club: Pick<MyClub, 'newPostCount'>) => (club.newPostCount ? `새 글 ${club.newPostCount > 99 ? '99+' : club.newPostCount}개` : undefined);
export const cohortText = (cohort: number | undefined) => (cohort ? `${cohort}기` : undefined);
/** '힙합, 락킹 외 2' */
export const genresText = (m: Pick<Member, 'genres'>) => {
  const more = m.genres.length - 2;
  return [m.genres.slice(0, 2).map((g) => GENRES[g]).join(', '), more > 0 ? ` 외 ${more}` : ''].join('');
};
export const memberRole = (m: Member) => (m.owner ? '소유자' : roleName(m.role));
