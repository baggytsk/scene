import { router } from 'expo-router';
import { FlatList } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { useRoles } from '../../../../../club/api';
import { PERMISSIONS } from '../../../../../club/codes';
import { roleName } from '../../../../../club/members';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { ListLoading } from '../../../../../ui/blocks';
import { Badge, ErrorText, HeaderAction, Note, Row } from '../../../../../ui/kit';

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
            title={roleName(item)}
            sub={`${item.defaultJoin ? '가입 기본, ' : ''}${item.permissions.length ? item.permissions.map((p) => PERMISSIONS[p]).join(', ') : '보기만'}`}
            right={<Badge label={`${item.memberCount}명`} />}
            onPress={() => router.push(`/clubs/${clubId}/manage/roles/${item.roleId}`)}
          />
        )}
        ListEmptyComponent={roles.isPending ? <ListLoading what="역할을" /> : undefined}
        ListFooterComponent={<Note>소유자는 역할과 상관없이 모든 권한을 가져요. 한 사람에게만 운영 권한을 주려면 부원 목록에서 매니저로 정해 주세요.</Note>}
      />
    </ManageScreen>
  );
}
