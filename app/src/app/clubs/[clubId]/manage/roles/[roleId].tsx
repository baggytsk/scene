import { router, useLocalSearchParams } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView } from 'react-native';
import { ApiError, messageOf } from '../../../../../api/errors';
import { useDeleteRole, useRoles, useSaveRole } from '../../../../../club/api';
import { PERMISSIONS, permissionCodes, type Permission } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { Button, Empty, ErrorText, Field, Note, Section, SwitchRow, confirm } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

const HINTS: Record<Permission, string> = {
  POST_WRITE: '게시판 글, 댓글',
  RESERVATION_CREATE: '연습 공간, 물품',
  NOTICE_MANAGE: '공지 등록, 고정',
  RESERVATION_APPROVE: '승인, 거절, 시간 차단, 반납',
  RESOURCE_MANAGE: '등록, 수정, 사용 규칙',
  MEMBER_MANAGE: '가입 승인, 내보내기, 역할, 실명 보기',
  CLUB_MANAGE: '동아리 정보, 동아리 행사',
};

/**
 * 역할 만들기(roleId = new) · 고치기 · 지우기.
 * 내게 없는 권한 · 내 역할 같은 규칙은 앱이 미리 막지 않고 서버 안내를 그대로 보인다
 */
export default function RoleEdit() {
  const { roleId } = useLocalSearchParams<{ roleId: string }>();
  const { clubId, club } = useManaged();
  const roles = useRoles(clubId);
  const save = useSaveRole(clubId);
  const remove = useDeleteRole(clubId);
  const creating = roleId === 'new';
  const role = roles.data?.items?.find((r) => r.roleId === roleId);
  const [name, setName] = useState('');
  const [perms, setPerms] = useState<Permission[]>([]);
  const [error, setError] = useState<{ name?: string; form?: string }>({});

  useEffect(() => {
    if (role) {
      setName(role.name);
      setPerms(role.permissions);
    }
  }, [role]);

  const toggle = (p: Permission) => setPerms((list) => (list.includes(p) ? list.filter((x) => x !== p) : [...list, p]));

  const submit = async () => {
    setError({});
    try {
      await save.mutateAsync({ roleId: creating ? undefined : roleId, body: { name, permissions: perms } });
      router.back();
    } catch (e) {
      const field = e instanceof ApiError ? e.fieldError('name') : undefined;
      setError(field ? { name: field } : { form: messageOf(e) });
    }
  };

  const doDelete = async () => {
    if (!role) return;
    const message = role.memberCount
      ? `${role.name} 역할의 부원 ${role.memberCount}명은 가입 기본 역할로 옮겨져요.`
      : `${role.name} 역할이 사라져요.`;
    if (!(await confirm('역할을 삭제할까요?', message, '삭제하기'))) return;
    setError({});
    try {
      await remove.mutateAsync(role.roleId);
      router.back();
    } catch (e) {
      setError({ form: messageOf(e) });
    }
  };

  return (
    <ManageScreen title={creating ? '역할 만들기' : '역할 고치기'} club={club} need="MEMBER_MANAGE" footer={creating || role ? <Button label={creating ? '역할 만들기' : '저장하기'} onPress={submit} busy={save.isPending} disabled={!name.trim()} /> : undefined}>
      {!creating && !role ? (
        <Empty title={roles.isPending ? '불러오는 중…' : '이 역할이 없어요'} />
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.md, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
          <Field label="이름" value={name} onChangeText={setName} error={error.name} maxLength={20} />
          <Section title="권한" />
          {permissionCodes.map((p) => (
            <SwitchRow key={p} label={PERMISSIONS[p]} sub={HINTS[p]} value={perms.includes(p)} onChange={() => toggle(p)} />
          ))}
          <Note>바꾼 권한은 저장하기를 눌러야 적용돼요.</Note>
          <ErrorText>{error.form}</ErrorText>
          {role ? (
            role.defaultJoin ? (
              <Note>가입 기본 역할은 지울 수 없어요. 가입 설정에서 다른 역할로 바꾼 뒤 지워 주세요</Note>
            ) : (
              <Button variant="plain" label="역할 삭제하기" onPress={doDelete} busy={remove.isPending} />
            )
          ) : null}
        </ScrollView>
      )}
    </ManageScreen>
  );
}
