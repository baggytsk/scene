import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { useRoles } from '../../../../../club/api';
import { PERMISSIONS } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { Button, Empty, ErrorText, Row, Sub } from '../../../../../ui/kit';

/** S-44 역할 · 권한. 보기는 활동 부원 모두에게 기본이라 권한 목록에 없다 */
export default function Roles() {
  const { clubId, club } = useManaged();
  const roles = useRoles(clubId);

  return (
    <ManageScreen title="역할 · 권한" club={club} need="MEMBER_MANAGE">
      <ErrorText>{roles.error ? messageOf(roles.error) : undefined}</ErrorText>
      <FlatList
        data={roles.data?.items ?? []}
        keyExtractor={(r) => r.roleId}
        renderItem={({ item }) => (
          <Row
            title={`${item.name} · ${item.memberCount}명${item.defaultJoin ? ' · 가입 기본' : ''}`}
            sub={item.permissions.length ? item.permissions.map((p) => PERMISSIONS[p]).join(' · ') : '보기만'}
            onPress={() => router.push(`/clubs/${clubId}/manage/roles/${item.roleId}`)}
          />
        )}
        ListEmptyComponent={roles.isPending ? <Empty>불러오는 중…</Empty> : undefined}
        ListFooterComponent={<Sub>소유자는 역할과 상관없이 모든 권한을 가져요</Sub>}
      />
      <Button label="역할 만들기" onPress={() => router.push(`/clubs/${clubId}/manage/roles/new`)} />
    </ManageScreen>
  );
}
