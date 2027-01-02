import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { useMe } from '../../../../../auth/session';
import { covers, useAssignRoles, useKick, useMembers, useRoles, useKnowsNewFields, useSetCohort, type Member, type RoleItem } from '../../../../../club/api';
import { CohortField } from '../../../../../club/CohortField';
import { GENRES, PERMISSIONS, type Permission } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { UNKNOWN_ROLE, cohortText, lockedReason, memberRole, operating } from '../../../../../club/members';
import { ReportRows } from '../../../../../report/ReportMenu';
import { monthDay, seoulDate } from '../../../../../reservation/seoul';
import { InfoBox, MenuRow, PersonHead, RadioCard } from '../../../../../ui/blocks';
import { Button, Empty, ErrorText, Header, Loading, Note, Screen, Section, Sheet, Sub, Title, confirm, goBackOr, notify } from '../../../../../ui/kit';
import { useConfirmLeave } from '../../../../../ui/leave';
import { space } from '../../../../../ui/tokens';

/** S-40C 부원 관리: 역할 바꾸기 · 내보내기 */
export default function ManageMember() {
  const { userId } = useLocalSearchParams<{ userId: string }>();
  const { clubId, club, perms, owner } = useManaged();
  const me = useMe();
  const members = useMembers(clubId);
  const roles = useRoles(clubId, perms.has('MEMBER_MANAGE'));
  const knowsNew = useKnowsNewFields(clubId);
  const kick = useKick(clubId);
  const setCohort = useSetCohort(clubId);
  /** 고치는 중인 기수 */
  const [cohort, editCohort] = useState<string>();
  const [changing, setChanging] = useState(false);
  if (club.isPending || members.isPending || roles.isLoading) return <Loading />;

  const m = members.data?.items?.find((x) => x.userId === userId);
  const items = roles.data?.items ?? [];
  const locked = m && lockedReason(m, { userId: me.data?.publicId, owner, perms }, roles.data?.items);
  const back = () => goBackOr(`/clubs/${clubId}/members`);
  if (m && changing && !locked && roles.data) {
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

  const facts = m
    ? [
        { label: '실명', value: m.realName },
        { label: '역할', value: memberRole(m) },
        { label: '주 장르', value: GENRES[m.genres[0]] },
        { label: '가입일', value: m.joinedAt && `${seoulDate(m.joinedAt).slice(0, 4)}년 ${monthDay(seoulDate(m.joinedAt))}` },
      ].flatMap(({ label, value }) => (value ? [{ label, value }] : []))
    : [];

  return (
    <ManageScreen form title="부원 관리" club={club} need="MEMBER_MANAGE">
      {!m ? (
        <Empty title={members.error ? messageOf(members.error) : '이 부원이 없어요'} />
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <PersonHead uri={m.profilePhotoThumbUrl} name={m.nickname} sub={m.bio} />
          <InfoBox items={facts} />
          {locked ? <Note>{locked === '나' ? '내 역할은 부원 관리 권한이 있는 다른 사람이 바꿀 수 있어요.' : locked === '소유자' ? '소유자의 역할은 바꿀 수 없어요.' : locked === UNKNOWN_ROLE ? '이 부원의 역할을 확인하지 못해 바꿀 수 없어요.' : '내게 없는 권한을 가진 부원이라 바꿀 수 없어요.'}</Note> : null}
          {roles.error ? (
            <View style={{ gap: space.sm }}>
              <ErrorText>{`역할을 불러오지 못했어요. ${messageOf(roles.error)}`}</ErrorText>
              <Button variant="secondary" label="다시 시도" onPress={() => void roles.refetch()} busy={roles.isRefetching} />
            </View>
          ) : null}
          <View>
            <Section title="관리" />
            {locked || !roles.data ? null : <MenuRow icon="shield" title="역할 바꾸기" onPress={() => setChanging(true)} />}
            {/* 앞 서버는 기수를 모른다 */}
            {knowsNew ? <MenuRow last={!!locked} icon="list" title="기수 바꾸기" sub={cohortText(m.cohort) ?? '기수 없음'} onPress={() => editCohort(m.cohort ? String(m.cohort) : '')} /> : null}
            {locked ? null : <MenuRow last icon="close" title="동아리에서 내보내기" onPress={() => !kick.isPending && void doKick()} />}
          </View>
          {m.realName ? <Note>실명은 부원 관리 권한이 있는 사람에게만 보여요.</Note> : null}
          {locked === '나' ? null : (
            <View>
              <ReportRows target={{ type: 'USER', id: m.userId, clubId, author: { userId: m.userId, name: m.nickname, blockNote: m.owner ? '이 동아리의 소유자예요. 차단해도 소유자의 권한과 내 역할은 그대로예요.' : undefined } }} onBlocked={blocked} />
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

/** S-40E 역할 변경 */
function ChangeRole({ clubId, member, roles, mine, onBack }: { clubId: string; member: Member; roles: RoleItem[]; mine: Set<Permission>; onBack: () => void }) {
  const assign = useAssignRoles(clubId);
  const [roleId, setRoleId] = useState(member.role.roleId);
  useConfirmLeave(false, onBack);
  const same = roleId === member.role.roleId;

  const submit = async () => {
    const of = (id: string) => roles.find((r) => r.roleId === id)?.permissions ?? [];
    const had = of(member.role.roleId);
    const gained = of(roleId).filter((p) => !had.includes(p));
    if (operating(gained) && !(await confirm(`${member.nickname}님에게 운영 권한을 줄까요?`, `${gained.map((p) => PERMISSIONS[p]).join(', ')} 권한을 새로 받아요.`, '역할 바꾸기'))) return;
    try {
      await assign.mutateAsync({ roleId, userIds: [member.userId] });
      onBack();
    } catch (e) {
      notify('역할을 바꾸지 못했어요', messageOf(e));
    }
  };

  return (
    <Screen footer={<Button label="역할 바꾸기" onPress={submit} busy={assign.isPending} disabled={same} />}>
      <Header title="역할 변경" onBack={onBack} />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xl }}>
        <View style={{ gap: space.sm }}>
          <Title>{member.nickname}</Title>
          <Sub>{`지금 역할: ${memberRole(member)}`}</Sub>
        </View>
        <View style={{ gap: space.sm }}>
          {roles.map((r) => {
            const off = !covers(mine, r.permissions);
            return <RadioCard outline key={r.roleId} title={r.name} sub={[r.permissions.map((p) => PERMISSIONS[p]).join(', ') || '보기만', off ? '내게 없는 권한이 있어 줄 수 없어요' : ''].filter(Boolean).join('\n')} on={r.roleId === roleId} disabled={off} onPress={() => setRoleId(r.roleId)} />;
          })}
        </View>
        <Note>새 역할은 역할, 권한 설정에서 만들 수 있어요.</Note>
      </ScrollView>
    </Screen>
  );
}
