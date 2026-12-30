import { router, useLocalSearchParams } from 'expo-router';
import { View } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useDeleteResource, useResources, useSaveResource } from '../../../../../reservation/api';
import { maintenanceState } from '../../../../../reservation/codes';
import { ResourceForm } from '../../../../../reservation/ResourceForm';
import { MenuRow } from '../../../../../ui/blocks';
import { Empty, ErrorText, Loading, Section, confirm } from '../../../../../ui/kit';

/** 공간 고치기 · 지우기 */
export default function EditSpace() {
  const { resourceId } = useLocalSearchParams<{ resourceId: string }>();
  const { clubId, club, perms } = useManaged();
  const list = useResources(clubId);
  const save = useSaveResource(clubId);
  const remove = useDeleteResource(clubId);
  const current = list.data?.items?.find((r) => r.resourceId === resourceId);

  const doDelete = async () => {
    if (await confirm('공간을 삭제할까요?', '시작 전 예약, 정기 예약이 모두 취소되고 담당자에게 알림이 가요.', '삭제하기', 'danger')) {
      remove.mutate(resourceId, { onSuccess: () => router.back() });
    }
  };

  return (
    <ManageScreen form title={current?.name ?? '공간'} club={club} need="RESOURCE_MANAGE">
      {list.isPending ? <Loading /> : null}
      {list.data && !current ? <Empty title="볼 수 없는 공간이에요">지워진 공간일 수 있어요.</Empty> : null}
      {current ? (
        <ResourceForm
          clubId={clubId}
          key={current.resourceId}
          current={current}
          busy={save.isPending}
          onSubmit={async (body) => {
            await save.mutateAsync({ resourceId, body });
            router.back();
          }}
        >
          <View>
            {perms.has('RESERVATION_APPROVE') ? <Section title="점검, 차단" /> : null}
            {perms.has('RESERVATION_APPROVE') ? <MenuRow icon="lock" title="점검, 차단 관리" sub="점검 중에는 부원이 예약할 수 없어요" badge={current.maintenance && maintenanceState(current.maintenance)} onPress={() => router.push(`/clubs/${clubId}/reservations/spaces/${resourceId}/closures`)} /> : null}
            <MenuRow last danger icon="trash" title="공간 삭제하기" onPress={() => !remove.isPending && void doDelete()} />
          </View>
          <ErrorText>{remove.error ? messageOf(remove.error) : undefined}</ErrorText>
        </ResourceForm>
      ) : null}
    </ManageScreen>
  );
}
