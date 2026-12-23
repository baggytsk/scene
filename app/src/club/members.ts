import type { Member } from './api';
import { covers } from './api';
import type { Permission } from './codes';

/** 역할을 바꾸거나 내보낼 수 없는 까닭. 없으면 할 수 있다 (판정은 서버가 다시 한다) */
export function lockedReason(m: Member, my: { userId?: string; owner: boolean; perms: Set<Permission> }, rolePerms: readonly Permission[] | undefined): string | undefined {
  if (m.userId === my.userId) return '나';
  if (m.owner) return '소유자';
  if (!my.owner && !covers(my.perms, rolePerms)) return '내게 없는 권한을 가진 역할';
  return undefined;
}

export const memberName = (m: Member) => (m.realName ? `${m.nickname} (${m.realName})` : m.nickname);
export const memberRole = (m: Member) => (m.owner ? '소유자' : m.role.name);
