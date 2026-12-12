import { router, useLocalSearchParams } from 'expo-router';
import { View } from 'react-native';
import { messageOf } from '../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../club/manage';
import { useDeleteResource, useResources, useSaveResource } from '../../../../../reservation/api';
import { ResourceForm } from '../../../../../reservation/ResourceForm';
import { Button, Empty, ErrorText, Loading, confirm } from '../../../../../ui/kit';

/** 공간 고치기 · 지우기 */
export default function EditSpace() {
  const { resourceId } = useLocalSearchParams<{ resourceId: string }>();
  const { clubId, club } = useManaged();
  const list = useResources(clubId);
  const save = useSaveResource(clubId);
  const remove = useDeleteResource(clubId);
  const current = list.data?.items?.find((r) => r.resourceId === resourceId);

  const doDelete = async () => {
    if (await confirm('공간을 지울까요?', '시작 전 예약 · 정기 예약이 모두 취소되고 담당자에게 알림이 가요.', '지우기')) {
      remove.mutate(resourceId, { onSuccess: () => router.back() });
    }
  };

  return (
    <ManageScreen title="공간" club={club} need="RESOURCE_MANAGE">
      {list.isPending ? <Loading /> : null}
      {list.data && !current ? <Empty>볼 수 없어요. 지워진 공간일 수 있어요</Empty> : null}
      {current ? (
        <View style={{ flex: 1, gap: 12 }}>
          <ResourceForm
            key={current.resourceId}
            current={current}
            busy={save.isPending}
            onSubmit={async (body) => {
              await save.mutateAsync({ resourceId, body });
              router.back();
            }}
          />
          <ErrorText>{remove.error ? messageOf(remove.error) : undefined}</ErrorText>
          <Button variant="plain" label="공간 지우기" busy={remove.isPending} onPress={doDelete} />
        </View>
      ) : null}
    </ManageScreen>
  );
}
