import { router } from 'expo-router';
import { FlatList, View } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { useRoles } from '../../../../../club/api';
import { PERMISSIONS } from '../../../../../club/codes';
import { roleName } from '../../../../../club/members';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { ListLoading, MenuRow } from '../../../../../ui/blocks';
import { Badge, ErrorText, Note, Row } from '../../../../../ui/kit';
import { space } from '../../../../../ui/tokens';

/** S-44 역할 · 권한. 보기는 활동 부원 모두에게 기본이라 권한 목록에 없다 */
export default function Roles() {
  const { clubId, club, perms, owner } = useManaged();
  const roles = useRoles(clubId, perms.has('MEMBER_MANAGE'));

  return (
    <ManageScreen title="역할, 권한 설정" club={club} need="MEMBER_MANAGE">
      <Note>역할을 만들고 권한을 정해요. 만든 역할은 부원에게 줄 수 있어요.</Note>
      <ErrorText>{roles.error ? messageOf(roles.error) : undefined}</ErrorText>
      <FlatList
        data={roles.data?.items ?? []}
        keyExtractor={(r) => r.roleId}
        renderItem={({ item }) => (
          <Row
            title={roleName(item)}
            lines={2}
            subLines={2}
            sub={`${item.defaultJoin ? '가입 기본, ' : ''}${item.permissions.length ? item.permissions.map((p) => PERMISSIONS[p]).join(', ') : '보기만'}`}
            right={<Badge label={`${item.memberCount}명`} />}
            onPress={() => router.push(`/clubs/${clubId}/manage/roles/${item.roleId}`)}
          />
        )}
        ListEmptyComponent={roles.isPending ? <ListLoading what="역할을" /> : undefined}
        ListFooterComponent={
          <View style={{ gap: space.lg }}>
            <View>
              <MenuRow last={!owner} icon="plus" title="새 역할 만들기" sub="이름과 권한을 정해서 만들어요" onPress={() => router.push(`/clubs/${clubId}/manage/roles/new`)} />
              {owner ? <MenuRow last icon="my" title="소유자 이전하기" onPress={() => router.push(`/clubs/${clubId}/manage/transfer`)} /> : null}
            </View>
            <Note>소유자는 역할과 상관없이 모든 권한을 가져요. 한 사람에게만 운영 권한을 주려면 부원 목록에서 매니저로 정해 주세요.</Note>
          </View>
        }
        contentContainerStyle={{ paddingBottom: space.xxl }}
      />
    </ManageScreen>
  );
}
