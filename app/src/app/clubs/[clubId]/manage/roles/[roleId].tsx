import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../../api/errors';
import { covers, useDeleteRole, useRoles, useSaveRole } from '../../../../../club/api';
import { MEMBER_PERMISSIONS, OPERATION_PERMISSIONS, PERMISSIONS, permissionCodes, type Permission } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { operating, reservedName, roleName } from '../../../../../club/members';
import { PermissionSwitches } from '../../../../../club/PermissionSwitches';
import { InfoBox, MenuRow } from '../../../../../ui/blocks';
import { Button, Empty, ErrorState, ErrorText, Field, Note, confirm } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/**
 * 역할 만들기(roleId = new) · 고치기 · 지우기.
 * 운영 권한은 운영진 역할에만 새로 넣을 수 있다. 다른 역할에 이미 든 것은 빼기만 된다.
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
          : '내게 없는 권한이 있는 역할이라 고치거나 지울 수 없어요. 소유자나 그 권한이 있는 운영진이 할 수 있어요.';
  const same = !!role && name.trim() === role.name && perms.length === role.permissions.length && covers(new Set(perms), role.permissions);
  const kept = role?.staff ? [] : (role?.permissions ?? []).filter((p) => OPERATION_PERMISSIONS.includes(p));
  const shown = (role?.staff ? permissionCodes : [...MEMBER_PERMISSIONS, ...kept]).filter((p) => mine.has(p));

  const submit = async () => {
    setError({});
    // 전부터 쓰던 이름은 그대로 둘 수 있다. 운영진 역할은 '운영진'이 제 이름이다
    if (name.trim() !== role?.name && reservedName(name) && !(role?.staff && name.trim() === '운영진')) {
      setError({ name: '소유자, 회장, 운영진은 역할 이름으로 쓸 수 없어요.' });
      return;
    }
    const gained = perms.filter((p) => !role?.permissions.includes(p));
    if (role?.memberCount && operating(gained) && !(await confirm('운영 권한을 줄까요?', `${roleName(role)} 역할의 부원 ${role.memberCount}명이 ${gained.map((p) => PERMISSIONS[p]).join(', ')} 권한을 받아요.`, '저장하기'))) return;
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
    const message = role.memberCount
      ? `${roleName(role)} 역할의 부원 ${role.memberCount}명은 가입 기본 역할로 옮겨져요.`
      : `${roleName(role)} 역할이 사라져요.`;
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
              { label: '역할 이름', value: roleName(role) },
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
          {kept.length ? <Note>운영 권한은 빼면 이 역할에 다시 넣을 수 없어요.</Note> : null}
          {role?.staff ? null : <Note>운영 권한은 운영진 역할과 매니저에게만 새로 줄 수 있어요.</Note>}
          {mine.size < permissionCodes.length ? <Note>내게 있는 권한만 줄 수 있어요.</Note> : null}
          <Note>바꾼 권한은 저장하기를 눌러야 적용돼요.</Note>
          <ErrorText>{error.form}</ErrorText>
          {role ? (
            role.staff ? (
              <Note>운영진 역할은 지울 수 없어요.</Note>
            ) : role.defaultJoin ? (
              <Note>가입 기본 역할은 지울 수 없어요. 가입 설정에서 다른 역할로 바꾼 뒤 지워 주세요</Note>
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
