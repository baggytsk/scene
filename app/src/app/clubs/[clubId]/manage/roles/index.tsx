import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { useRoles } from '../../../../../club/api';
import { PERMISSIONS } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { Empty, ErrorText, HeaderAction, Row, Text } from '../../../../../ui/kit';
import { color, space, type } from '../../../../../ui/tokens';

/** S-44 역할 · 권한. 보기는 활동 부원 모두에게 기본이라 권한 목록에 없다 */
export default function Roles() {
  const { clubId, club } = useManaged();
  const roles = useRoles(clubId);

  return (
    <ManageScreen title="역할, 권한" club={club} need="MEMBER_MANAGE" right={<HeaderAction label="+ 역할" onPress={() => router.push(`/clubs/${clubId}/manage/roles/new`)} />}>
      <ErrorText>{roles.error ? messageOf(roles.error) : undefined}</ErrorText>
      <FlatList
        data={roles.data?.items ?? []}
        keyExtractor={(r) => r.roleId}
        renderItem={({ item }) => (
          <Row
            title={item.name}
            sub={`${item.memberCount}명, ${item.defaultJoin ? '가입 기본, ' : ''}${item.permissions.length ? item.permissions.map((p) => PERMISSIONS[p]).join(', ') : '보기만'}`}
            onPress={() => router.push(`/clubs/${clubId}/manage/roles/${item.roleId}`)}
          />
        )}
        ListEmptyComponent={roles.isPending ? <Empty>불러오는 중…</Empty> : undefined}
        ListFooterComponent={<Text style={[type.rowSub, { color: color.sub, paddingTop: space.md }]}>소유자는 역할과 상관없이 모든 권한을 가져요.</Text>}
      />
    </ManageScreen>
  );
}
