import { router } from 'expo-router';
import { Pressable, View, useWindowDimensions } from 'react-native';
import { isWeb } from '../../../../../auth/tokens';
import { messageOf } from '../../../../../api/errors';
import { useReorderRoles, useRoles } from '../../../../../club/api';
import { PERMISSIONS } from '../../../../../club/codes';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { ListLoading, MenuRow } from '../../../../../ui/blocks';
import { Badge, ErrorState, ErrorText, Note, Row, Text } from '../../../../../ui/kit';
import { DragList, DragScroll, HANDLE_WIDTH } from '../../../../../ui/DragList';
import { color, space, type } from '../../../../../ui/tokens';

/** S-44 역할 · 권한. 보기는 활동 부원 모두에게 기본이라 권한 목록에 없다 */
export default function Roles() {
  const { clubId, club, perms, owner } = useManaged();
  const roles = useRoles(clubId, perms.has('MEMBER_MANAGE'));
  const reorder = useReorderRoles(clubId);
  const items = roles.data?.items ?? [];
  const saveOrder = (next: typeof items) =>
    reorder.mutateAsync(next.map((r) => r.roleId)).catch((e) => {
      void roles.refetch();
      throw e;
    });
  const canMove = items.length > 1;
  const table = isWeb && useWindowDimensions().width > 1023;

  return (
    <ManageScreen title="역할, 권한 설정" club={club} need="MEMBER_MANAGE">
      {roles.isPending ? (
        <ListLoading what="역할을" />
      ) : !roles.data ? (
        <ErrorState message={messageOf(roles.error)} onRetry={() => void roles.refetch()} />
      ) : (
        <DragScroll showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingBottom: space.xxl }}>
          {table ? (
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 40, paddingRight: canMove ? HANDLE_WIDTH : 0, borderBottomWidth: 1, borderBottomColor: color.lineStrong }}>
              <Text style={[type.captionStrong, { flex: 1, minWidth: 0, color: color.sub }]}>역할</Text>
              <Text style={[type.captionStrong, { flex: 2, minWidth: 0, color: color.sub }]}>권한</Text>
              <Text style={[type.captionStrong, { width: 72, textAlign: 'right', color: color.sub }]}>부원</Text>
              <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.sub }]}>상세</Text>
            </View>
          ) : null}
          <DragList
            items={items}
            keyOf={(r) => r.roleId}
            nameOf={(r) => r.name}
            off={!canMove}
            onReorder={saveOrder}
            render={(item) => {
              const open = () => router.push(`/clubs/${clubId}/manage/roles/${item.roleId}`);
              const can = `${item.defaultJoin ? '가입 기본, ' : ''}${item.permissions.length ? item.permissions.map((p) => PERMISSIONS[p]).join(', ') : '보기만'}`;
              return table ? (
                <Pressable accessibilityRole="button" accessibilityLabel={`${item.name}, 부원 ${item.memberCount}명`} onPress={open} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 56, paddingVertical: space.sm }, pressed && { opacity: 0.7 }]}>
                  <Text style={[type.bodyStrong, { flex: 1, minWidth: 0 }]} numberOfLines={1}>{item.name}</Text>
                  <Text style={[type.caption, { flex: 2, minWidth: 0, color: color.sub }]} numberOfLines={2}>{can}</Text>
                  <Text style={[type.caption, { width: 72, textAlign: 'right', color: color.sub }]}>{`${item.memberCount}명`}</Text>
                  <Text style={[type.captionStrong, { width: 64, textAlign: 'right', color: color.subStrong }]}>상세 보기</Text>
                </Pressable>
              ) : (
                <Row plain title={item.name} lines={2} subLines={2} sub={can} right={<Badge label={`${item.memberCount}명`} />} onPress={open} />
              );
            }}
          />
          <ErrorText>{reorder.error ? messageOf(reorder.error) : undefined}</ErrorText>
          <View style={{ gap: space.lg }}>
            <View>
              <MenuRow last={!owner} icon="plus" title="새 역할 만들기" onPress={() => router.push(`/clubs/${clubId}/manage/roles/new`)} />
              {owner ? <MenuRow last icon="my" title="소유자 이전하기" onPress={() => router.push(`/clubs/${clubId}/manage/transfer`)} /> : null}
            </View>
            <Note>{canMove ? '부원 목록도 이 순서로 보여요. 소유자는 항상 모든 권한을 가져요.' : '소유자는 항상 모든 권한을 가져요.'}</Note>
          </View>
        </DragScroll>
      )}
    </ManageScreen>
  );
}
