import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../../api/errors';
import { useMe } from '../../../../../auth/session';
import { covers, useAssignRoles, useKick, useMembers, useRoles, useSetCohort, useSetManager, type Member, type RoleItem } from '../../../../../club/api';
import { CohortField } from '../../../../../club/CohortField';
import { GENRES, MEMBER_PERMISSIONS, OPERATION_PERMISSIONS, PERMISSIONS, permissionCodes, type Permission } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { cohortText, lockedReason, memberRole, roleName } from '../../../../../club/members';
import { PermissionSwitches } from '../../../../../club/PermissionSwitches';
import { ReportRows } from '../../../../../report/ReportMenu';
import { monthDay, seoulDate } from '../../../../../reservation/seoul';
import { RadioCard } from '../../../../../ui/blocks';
import { Avatar, Button, Empty, Field, Header, InfoRow, Loading, Note, Screen, Section, Sheet, Sub, Title, confirm, goBackOr, notify } from '../../../../../ui/kit';
import { useFormScroll } from '../../../../../ui/keyboard';
import { useConfirmLeave } from '../../../../../ui/leave';
import { space } from '../../../../../ui/tokens';

/** 역할 고르기에서 '매니저' 줄. 역할 번호와 겹치지 않는다 */
const MANAGER = 'manager';

/** S-40C 부원 관리: 역할 바꾸기 · 내보내기 */
export default function ManageMember() {
  const { userId } = useLocalSearchParams<{ userId: string }>();
  const { clubId, club, perms, owner } = useManaged();
  const me = useMe();
  const members = useMembers(clubId);
  const roles = useRoles(clubId);
  const kick = useKick(clubId);
  const setCohort = useSetCohort(clubId);
  /** 고치는 중인 기수 */
  const [cohort, editCohort] = useState<string>();
  const [changing, setChanging] = useState(false);
  if (club.isPending || members.isPending || roles.isPending) return <Loading />;

  const m = members.data?.items?.find((x) => x.userId === userId);
  const items = roles.data?.items ?? [];
  const locked = m && lockedReason(m, { userId: me.data?.publicId, owner, perms }, items);
  const back = () => goBackOr(`/clubs/${clubId}/members`);
  if (m && changing && !locked) {
    return <ChangeRole clubId={clubId} member={m} roles={items} mine={perms} onBack={() => setChanging(false)} />;
  }

  const doKick = async () => {
    if (!m || !(await confirm(`${m.nickname}님을 내보낼까요?`, '예약과 게시판을 볼 수 없게 돼요. 쓴 글과 댓글은 남아요.', '내보내기'))) return;
    try {
      await kick.mutateAsync(m.userId);
      back();
    } catch (e) {
      notify('내보내지 못했어요', messageOf(e));
    }
  };

  const blocked = () => {
    back();
    notify('차단했어요', '프로필의 차단 목록에서 풀 수 있어요.');
  };

  const saveCohort = async () => {
    try {
      await setCohort.mutateAsync({ userId, cohort: cohort ? Number(cohort) : undefined });
      editCohort(undefined);
    } catch (e) {
      notify('기수를 바꾸지 못했어요', messageOf(e));
    }
  };

  return (
    <ManageScreen title="부원 관리" club={club} need="MEMBER_MANAGE">
      {!m ? (
        <Empty title={members.error ? messageOf(members.error) : '이 부원이 없어요'} />
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <View style={{ alignSelf: 'center', paddingTop: space.sm, paddingBottom: space.md }}>
            <Avatar uri={m.profilePhotoThumbUrl} name={m.nickname} size={96} />
          </View>
          <View style={{ gap: space.sm }}>
            <Title>{m.nickname}</Title>
            <Sub>{[m.bio, memberRole(m)].filter(Boolean).join(', ')}</Sub>
          </View>
          <View>
            {m.realName ? <InfoRow label="실명" value={m.realName} /> : null}
            <InfoRow label="역할" value={memberRole(m)} onPress={locked ? undefined : () => setChanging(true)} />
            {m.managerPermissions ? <InfoRow label="권한" value={m.managerPermissions.map((p) => PERMISSIONS[p]).join(', ')} /> : null}
            <InfoRow label="기수" value={cohortText(m.cohort) ?? '없음'} onPress={() => editCohort(m.cohort ? String(m.cohort) : '')} />
            {m.genres.length ? <InfoRow label="주 장르" value={m.genres.map((g) => GENRES[g]).join(', ')} /> : null}
            {m.joinedAt ? <InfoRow label="가입일" value={`${seoulDate(m.joinedAt).slice(0, 4)}년 ${monthDay(seoulDate(m.joinedAt))}`} /> : null}
          </View>
          {locked ? (
            <Note>{locked === '나' ? '내 역할은 다른 운영진이 바꿀 수 있어요.' : locked === '소유자' ? '소유자의 역할은 바꿀 수 없어요.' : '내게 없는 권한을 가진 부원이라 바꿀 수 없어요.'}</Note>
          ) : (
            <View>
              <Section title="관리" />
              <InfoRow label="역할 바꾸기" onPress={() => setChanging(true)} />
              <InfoRow label="동아리에서 내보내기" onPress={() => !kick.isPending && void doKick()} />
              <Note>실명은 부원을 관리하는 사람에게만 보여요.</Note>
            </View>
          )}
          {locked === '나' ? null : (
            <View>
              <ReportRows target={{ type: 'USER', id: m.userId, clubId, author: { userId: m.userId, name: m.nickname } }} onBlocked={blocked} />
            </View>
          )}
        </ScrollView>
      )}
      {m && cohort !== undefined ? (
        <Sheet title="기수" onClose={() => editCohort(undefined)}>
          <CohortField value={cohort} onChange={editCohort} hint={userId === me.data?.publicId ? undefined : '바꾸면 이 부원에게 알림이 가요. 비우면 지워져요.'} />
          <Button label="저장하기" onPress={saveCohort} busy={setCohort.isPending} disabled={cohort === String(m.cohort ?? '')} />
        </Sheet>
      ) : null}
    </ManageScreen>
  );
}

/** 매니저 이름으로 쓸 수 없는 말. 서버와 같다 (띄어쓰기는 보지 않는다) */
const RESERVED = ['소유자', '회장', '운영진'];

/** S-40E 역할 변경. 매니저를 고르면 이 사람만의 이름과 권한을 정한다 */
function ChangeRole({ clubId, member, roles, mine, onBack }: { clubId: string; member: Member; roles: RoleItem[]; mine: Set<Permission>; onBack: () => void }) {
  const assign = useAssignRoles(clubId);
  const manager = useSetManager(clubId);
  const was = member.role.manager;
  const [roleId, setRoleId] = useState(was ? MANAGER : member.role.roleId);
  const [name, setName] = useState(was ? member.role.name : '');
  const [perms, setPerms] = useState<Permission[]>(member.managerPermissions ?? MEMBER_PERMISSIONS.filter((p) => mine.has(p)));
  const [nameError, setNameError] = useState<string>();
  const scroll = useFormScroll();
  useConfirmLeave(false, onBack);

  const joining = roles.find((r) => r.defaultJoin);
  const order = [...roles.filter((r) => r.defaultJoin), ...roles.filter((r) => r.staff && !r.defaultJoin)];
  const rest = roles.filter((r) => !order.includes(r));
  const picking = roleId === MANAGER;
  const operates = perms.some((p) => OPERATION_PERMISSIONS.includes(p));
  // 운영 권한이 없으면 매니저가 아니라 부원이 된다
  const target = picking ? (operates ? undefined : joining?.roleId) : roleId;
  const same = target ? target === member.role.roleId : was && name.trim() === member.role.name && perms.length === member.managerPermissions?.length && covers(new Set(perms), member.managerPermissions);

  const submit = async () => {
    setNameError(undefined);
    if (!target && RESERVED.includes(name.replace(/\s/g, ''))) {
      setNameError('소유자, 회장, 운영진은 매니저 이름으로 쓸 수 없어요.');
      return;
    }
    try {
      if (target) await assign.mutateAsync({ roleId: target, userIds: [member.userId] });
      else await manager.mutateAsync({ userId: member.userId, name: name.trim(), permissions: perms });
      onBack();
    } catch (e) {
      const field = e instanceof ApiError ? e.fieldError('name') : undefined;
      if (field) setNameError(field);
      else notify('역할을 바꾸지 못했어요', messageOf(e));
    }
  };

  const card = (r: RoleItem) => (
    <RadioCard key={r.roleId} title={roleName(r)} sub={r.permissions.map((p) => PERMISSIONS[p]).join(', ') || '보기만'} on={r.roleId === roleId} disabled={!covers(mine, r.permissions)} onPress={() => setRoleId(r.roleId)} />
  );
  return (
    <Screen footer={<Button label={picking && was && operates ? '저장하기' : '역할 바꾸기'} onPress={submit} busy={assign.isPending || manager.isPending} disabled={same || (picking && (operates ? !name.trim() : !joining))} />}>
      <Header title="역할 변경" onBack={onBack} />
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xl }} keyboardShouldPersistTaps="handled">
        <View style={{ gap: space.sm }}>
          <Title>{member.nickname}</Title>
          <Sub>{`지금 역할은 '${memberRole(member)}'이에요.`}</Sub>
        </View>
        <View style={{ gap: space.sm }}>
          {order.map(card)}
          <RadioCard title="매니저" sub="이 사람에게만 이름과 권한을 따로 정해요" on={picking} onPress={() => setRoleId(MANAGER)} />
          {rest.map(card)}
        </View>
        {picking ? (
          <>
            <Field label="매니저 이름" value={name} onChangeText={setName} error={nameError} placeholder="예약 담당" maxLength={20} onFocus={scroll.onFocus} />
            <PermissionSwitches shown={permissionCodes.filter((p) => mine.has(p))} value={perms} onChange={setPerms} />
            {mine.size < permissionCodes.length ? <Note>내게 있는 권한만 줄 수 있어요.</Note> : null}
            {operates ? null : <Note>{same ? '운영 권한을 하나 이상 켜야 매니저로 정할 수 있어요.' : `운영 권한이 없어 부원(${joining ? roleName(joining) : '기본 역할'})으로 저장돼요.`}</Note>}
          </>
        ) : was ? (
          <Note>다른 역할로 바꾸면 매니저 이름과 권한이 사라져요.</Note>
        ) : null}
        {same && (!picking || operates) ? <Note>{picking ? '지금과 같아요. 이름이나 권한을 바꾸면 저장할 수 있어요.' : '지금 역할과 같아요. 다른 역할을 고르면 바꿀 수 있어요.'}</Note> : null}
      </ScrollView>
    </Screen>
  );
}
