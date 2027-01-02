import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../../api/errors';
import { covers, useDeleteRole, useRoles, useSaveRole } from '../../../../../club/api';
import { MEMBER_PERMISSIONS, OPERATION_PERMISSIONS, PERMISSIONS, permissionCodes, type Permission } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { operating } from '../../../../../club/members';
import { PermissionSwitches } from '../../../../../club/PermissionSwitches';
import { InfoBox, MenuRow } from '../../../../../ui/blocks';
import { Button, Empty, ErrorState, ErrorText, Field, Note, confirm } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/**
 * 역할 만들기(roleId = new) · 고치기 · 지우기.
 * 모든 역할의 이름과 권한을 자유롭게 정한다. 가입하면 받는 역할만 운영 권한을 넣거나 지울 수 없다.
 * 소유자가 아니면 내 역할과, 내게 없는 권한이 든 역할은 보기만 한다 (서버가 다시 막는다)
 */
export default function RoleEdit() {
  const { roleId } = useLocalSearchParams<{ roleId: string }>();
  const { clubId, club, perms: mine, owner } = useManaged();
  const roles = useRoles(clubId, mine.has('MEMBER_MANAGE'));
  const save = useSaveRole(clubId);
  const remove = useDeleteRole(clubId);
  const creating = roleId === 'new';
  const role = roles.data?.items?.find((r) => r.roleId === roleId);
  // 고치기 전에는 서버 값을 따라간다: 다시 읽혀도 고치던 것이 지워지지 않는다
  const [typed, setName] = useState<string>();
  const [picked, setPerms] = useState<Permission[]>();
  const name = typed ?? role?.name ?? '';
  const perms = picked ?? role?.permissions ?? [];
  const [error, setError] = useState<{ name?: string; form?: string }>({});

  const locked =
    !role || owner
      ? undefined
      : role.roleId === club.data?.myMembership?.role?.roleId
        ? '내 역할은 소유자만 고칠 수 있어요.'
        : covers(mine, role.permissions)
          ? undefined
          : '내게 없는 권한이 있는 역할이라 고치거나 지울 수 없어요. 소유자나 그 권한이 있는 사람이 할 수 있어요.';
  const same = !!role && name.trim() === role.name && perms.length === role.permissions.length && covers(new Set(perms), role.permissions);
  // 가입하면 받는 역할에는 운영 권한을 새로 넣지 않는다. 전부터 든 것은 빼기만 된다
  const kept = role?.defaultJoin ? role.permissions.filter((p) => OPERATION_PERMISSIONS.includes(p)) : [];
  const shown = (role?.defaultJoin ? [...MEMBER_PERMISSIONS, ...kept] : permissionCodes).filter((p) => mine.has(p));

  const submit = async () => {
    setError({});
    const gained = perms.filter((p) => !role?.permissions.includes(p));
    if (role?.memberCount && operating(gained) && !(await confirm('운영 권한을 줄까요?', `${role.name} 역할의 부원 ${role.memberCount}명이 ${gained.map((p) => PERMISSIONS[p]).join(', ')} 권한을 받아요.`, '저장하기'))) return;
    try {
      await save.mutateAsync({ roleId: creating ? undefined : roleId, name, permissions: perms });
      router.back();
    } catch (e) {
      const field = e instanceof ApiError ? e.fieldError('name') : undefined;
      setError(field ? { name: field } : { form: messageOf(e) });
    }
  };

  const doDelete = async () => {
    if (!role) return;
    const joining = roles.data?.items?.find((r) => r.defaultJoin)?.name;
    const message = role.memberCount
      ? `${role.name} 역할의 부원 ${role.memberCount}명은 '${joining}' 역할로 바뀌어요.`
      : `${role.name} 역할이 사라져요.`;
    if (!(await confirm('역할을 삭제할까요?', message, '삭제하기', 'danger'))) return;
    setError({});
    try {
      await remove.mutateAsync(role.roleId);
      router.back();
    } catch (e) {
      setError({ form: messageOf(e) });
    }
  };

  return (
    <ManageScreen form title={creating ? '역할 만들기' : '역할 편집'} club={club} need="MEMBER_MANAGE" footer={creating || (role && !locked) ? <Button label={creating ? '역할 만들기' : '저장하기'} onPress={submit} busy={save.isPending} disabled={!name.trim() || same} /> : undefined}>
      {!creating && !role ? (
        roles.error ? <ErrorState message={messageOf(roles.error)} onRetry={() => void roles.refetch()} /> : <Empty title={roles.isPending ? '불러오는 중…' : '이 역할이 없어요'} />
      ) : role && locked ? (
        <ScrollView contentContainerStyle={{ gap: space.md, paddingBottom: space.xxl }}>
          <InfoBox
            items={[
              { label: '역할 이름', value: role.name },
              { label: '권한', value: role.permissions.map((p) => PERMISSIONS[p]).join(', ') || '보기만' },
              { label: '부원', value: `${role.memberCount}명` },
            ]}
          />
          <Note>{locked}</Note>
        </ScrollView>
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.md, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
          <Field label="역할 이름" value={name} onChangeText={setName} error={error.name} maxLength={20} />
          <PermissionSwitches shown={shown} value={perms} onChange={setPerms} />
          {role?.defaultJoin ? <Note>{kept.length ? '새로 가입한 사람도 이 권한을 받아요. 운영 권한은 빼 주세요. 빼면 다시 넣을 수 없어요.' : '가입하면 받는 역할이라 운영 권한은 넣을 수 없어요.'}</Note> : null}
          {mine.size < permissionCodes.length ? <Note>내게 있는 권한만 줄 수 있어요.</Note> : null}
          <ErrorText>{error.form}</ErrorText>
          {role ? (
            role.defaultJoin ? (
              <Note>지우려면 가입 방식에서 다른 역할을 먼저 골라 주세요.</Note>
            ) : (
              <View>
                <MenuRow last danger icon="trash" title="역할 삭제하기" onPress={() => !remove.isPending && void doDelete()} />
              </View>
            )
          ) : null}
        </ScrollView>
      )}
    </ManageScreen>
  );
}
