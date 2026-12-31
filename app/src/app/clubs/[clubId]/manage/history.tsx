import { useState } from 'react';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMemberHistory, useRoleHistory, type MemberRecord, type RoleRecord } from '../../../../club/api';
import { PERMISSIONS } from '../../../../club/codes';
import { label } from '../../../../reservation/seoul';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { ListLoading } from '../../../../ui/blocks';
import { Empty, ErrorState, ErrorText, Row, Segmented } from '../../../../ui/kit';
import { TableHead, TableRow, useWebOver } from '../../../../ui/table';

const MEMBER_ACTIONS: Record<MemberRecord['action'], string> = {
  CREATED: '동아리 만듦',
  APPLIED: '가입 신청',
  APPROVED: '가입 승인',
  AUTO_JOINED: '바로 가입',
  REJECTED: '가입 거절',
  CANCELED: '신청 취소',
  EXPIRED: '신청 만료',
  LEFT: '나감',
  KICKED: '내보냄',
  ROLE_CHANGED: '역할 바뀜',
  OWNER_TRANSFERRED: '소유자 이전',
  WITHDRAWN: '회원 탈퇴',
  CLUB_DELETED: '동아리 삭제',
};

const ROLE_ACTIONS: Record<string, string> = { CREATED: '만듦', UPDATED: '고침', DELETED: '지움' };

const KINDS = [
  { value: 'members', label: '가입, 역할 지정' },
  { value: 'roles', label: '역할 변경' },
] as const;

const when = (iso: string) => label(iso);

/** 처리한 사람이 비어 있는 소유자 이전과 그때 함께 바뀐 역할은 서비스 관리자가 바꾼 것 */
function handler(r: MemberRecord): string {
  if (!r.actor) return r.action === 'OWNER_TRANSFERRED' || r.action === 'ROLE_CHANGED' ? '처리 SCENE 운영팀' : '';
  return r.actor.userId === r.user.userId ? '' : `처리 ${r.actor.nickname ?? '(탈퇴한 회원)'}`;
}

function memberLine(r: MemberRecord) {
  const role = r.fromRole && r.toRole ? ` ${r.fromRole.name} → ${r.toRole.name}` : r.toRole ? `, ${r.toRole.name}` : '';
  return {
    cells: [when(r.createdAt), r.user.nickname ?? '(탈퇴한 회원)', `${MEMBER_ACTIONS[r.action]}${role}`, handler(r).replace('처리 ', '') || '본인', r.reason ?? ''],
    title: `${r.user.nickname ?? '(탈퇴한 회원)'}, ${MEMBER_ACTIONS[r.action]}${role}`,
    sub: [when(r.createdAt), handler(r), r.reason ?? '']
      .filter(Boolean)
      .join(', '),
  };
}

function roleLine(r: RoleRecord) {
  const name = r.after?.name ?? r.before?.name ?? '';
  const renamed = r.before && r.after && r.before.name !== r.after.name ? ` (${r.before.name} → ${r.after.name})` : '';
  const perms = r.after ? r.after.permissions.map((p) => PERMISSIONS[p]).join(', ') || '보기만' : '';
  return {
    cells: [when(r.createdAt), r.member ? (r.member.nickname ?? '(탈퇴한 회원)') : name, `${r.member ? `매니저 ${name}, ` : ''}${ROLE_ACTIONS[r.action] ?? r.action}${renamed}`, r.actor.nickname ?? '(탈퇴한 회원)', perms],
    title: `${r.member ? `${r.member.nickname ?? '(탈퇴한 회원)'}님의 매니저 ` : ''}${name}, ${ROLE_ACTIONS[r.action] ?? r.action}${renamed}`,
    sub: [when(r.createdAt), r.actor.nickname ?? '(탈퇴한 회원)', perms].filter(Boolean).join(', '),
  };
}

const columnsOf = (kind: string) => [{ label: '언제' }, { label: kind === 'members' ? '부원' : '역할' }, { label: '내용', flex: 1.4 }, { label: '처리한 사람' }, { label: kind === 'members' ? '사유' : '권한', flex: 1.4 }];

/** 기록: 가입 · 역할 지정 / 역할 변경. 끝까지 내리면 더 읽는다 */
export default function History() {
  const { clubId, club, perms } = useManaged();
  const allowed = perms.has('MEMBER_MANAGE');
  const [kind, setKind] = useState<(typeof KINDS)[number]['value']>('members');
  const members = useMemberHistory(clubId, allowed && kind === 'members');
  const roles = useRoleHistory(clubId, allowed && kind === 'roles');
  const table = useWebOver();
  const columns = columnsOf(kind);
  const query = kind === 'members' ? members : roles;
  const lines =
    kind === 'members'
      ? (members.data?.pages ?? []).flatMap((p) => p.items ?? []).map((r, i) => ({ key: `m${i}`, ...memberLine(r) }))
      : (roles.data?.pages ?? []).flatMap((p) => p.items ?? []).map((r, i) => ({ key: `r${i}`, ...roleLine(r) }));

  return (
    <ManageScreen title="기록" club={club} need="MEMBER_MANAGE">
      <Segmented options={KINDS} value={kind} onChange={setKind} />
      <ErrorText>{query.data && query.error ? messageOf(query.error) : undefined}</ErrorText>
      <FlatList
        data={lines}
        keyExtractor={(l) => l.key}
        ListHeaderComponent={table && lines.length ? <TableHead columns={columns} /> : undefined}
        renderItem={({ item }) => (table ? <TableRow columns={columns} cells={item.cells} /> : <Row lines={2} subLines={0} title={item.title} sub={item.sub} />)}
        onEndReached={() => {
          if (query.hasNextPage && !query.isFetchingNextPage) void query.fetchNextPage();
        }}
        ListEmptyComponent={query.isPending ? <ListLoading what="기록을" /> : query.error ? <ErrorState message={messageOf(query.error)} onRetry={() => void query.refetch()} /> : <Empty title="기록이 없어요" />}
      />
    </ManageScreen>
  );
}
