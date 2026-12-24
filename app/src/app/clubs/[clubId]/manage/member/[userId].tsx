import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { useMe } from '../../../../../auth/session';
import { covers, useAssignRoles, useKick, useMembers, useRoles, type Member, type RoleItem } from '../../../../../club/api';
import { PERMISSIONS } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { lockedReason, memberRole } from '../../../../../club/members';
import { ReportRows } from '../../../../../report/ReportMenu';
import { monthDay, seoulDate } from '../../../../../reservation/seoul';
import { RadioCard } from '../../../../../ui/blocks';
import { Avatar, Button, Empty, Header, InfoRow, Loading, Note, Screen, Section, Sub, Title, confirm, goBackOr, notify } from '../../../../../ui/kit';
import { useConfirmLeave } from '../../../../../ui/leave';
import { space } from '../../../../../ui/tokens';

/** S-40C 부원 관리: 역할 바꾸기 · 내보내기 */
export default function ManageMember() {
  const { userId } = useLocalSearchParams<{ userId: string }>();
  const { clubId, club, perms, owner } = useManaged();
  const me = useMe();
  const members = useMembers(clubId);
  const roles = useRoles(clubId);
  const kick = useKick(clubId);
  const [changing, setChanging] = useState(false);
  if (club.isPending || members.isPending || roles.isPending) return <Loading />;

  const m = members.data?.items?.find((x) => x.userId === userId);
  const items = roles.data?.items ?? [];
  const locked = m && lockedReason(m, { userId: me.data?.publicId, owner, perms }, items.find((r) => r.roleId === m.role.roleId)?.permissions);
  const back = () => goBackOr(`/clubs/${clubId}/members`);
  if (m && changing && !locked) {
    return <ChangeRole clubId={clubId} member={m} roles={items} allowed={(r) => owner || covers(perms, r.permissions)} onBack={() => setChanging(false)} />;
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
            {m.joinedAt ? <InfoRow label="가입일" value={`${seoulDate(m.joinedAt).slice(0, 4)}년 ${monthDay(seoulDate(m.joinedAt))}`} /> : null}
          </View>
          {locked ? (
            <Note>{locked === '나' ? '내 역할은 다른 운영진이 바꿀 수 있어요.' : locked === '소유자' ? '소유자의 역할은 바꿀 수 없어요.' : '내게 없는 권한을 가진 부원이라 바꿀 수 없어요.'}</Note>
          ) : (
            <View>
              <Section title="관리" />
              <InfoRow label="역할 바꾸기" onPress={() => setChanging(true)} />
              <InfoRow danger label="동아리에서 내보내기" onPress={() => !kick.isPending && void doKick()} />
              <Note>실명은 부원을 관리하는 사람에게만 보여요.</Note>
            </View>
          )}
          {locked === '나' ? null : <ReportRows target={{ type: 'USER', id: m.userId, clubId, author: { userId: m.userId, name: m.nickname } }} onClose={() => undefined} />}
        </ScrollView>
      )}
    </ManageScreen>
  );
}

/** S-40E 역할 변경 */
function ChangeRole({ clubId, member, roles, allowed, onBack }: { clubId: string; member: Member; roles: RoleItem[]; allowed: (role: RoleItem) => boolean; onBack: () => void }) {
  const assign = useAssignRoles(clubId);
  const [roleId, setRoleId] = useState(member.role.roleId);
  useConfirmLeave(false, onBack);
  const same = roleId === member.role.roleId;
  const submit = async () => {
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
          <Sub>{`지금 역할은 '${member.role.name}'이에요.`}</Sub>
        </View>
        <View style={{ gap: space.sm }}>
          {roles.map((r) => (
            <RadioCard key={r.roleId} title={r.name} sub={r.permissions.map((p) => PERMISSIONS[p]).join(', ') || '보기만'} on={r.roleId === roleId} disabled={!allowed(r)} onPress={() => setRoleId(r.roleId)} />
          ))}
        </View>
        {same ? <Note>지금 역할과 같아요. 다른 역할을 고르면 바꿀 수 있어요.</Note> : null}
      </ScrollView>
    </Screen>
  );
}
