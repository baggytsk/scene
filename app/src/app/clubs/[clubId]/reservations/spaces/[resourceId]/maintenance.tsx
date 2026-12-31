import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf, overlapsOf } from '../../../../../../api/errors';
import { ManageScreen, useManaged } from '../../../../../../club/manage';
import { useResources, useSaveMaintenance, type Resource } from '../../../../../../reservation/api';
import { PUBLIC_HINT } from '../../../../../../reservation/codes';
import { DateHourPicker } from '../../../../../../reservation/DateHourPicker';
import { Overlaps, PendingOverlaps, useOverlapConfirm, usePendingOverlaps } from '../../../../../../reservation/Overlaps';
import { addDays, dayLabel, hourNow, toIso, todaySeoul } from '../../../../../../reservation/seoul';
import { Button, Empty, ErrorText, Field, Loading, SheetRow, Sub, Title, notify } from '../../../../../../ui/kit';
import { space } from '../../../../../../ui/tokens';

/** 서버 상한과 같다 */
const MAX_DAYS = 366;

/** 점검 켜기 · 이유와 끝나는 날 고치기 */
export default function MaintenanceScreen() {
  const { resourceId } = useLocalSearchParams<{ resourceId: string }>();
  const { clubId, club } = useManaged();
  const resources = useResources(clubId);
  const resource = resources.data?.items?.find((r) => r.resourceId === resourceId);
  return (
    <ManageScreen form title="점검" club={club} need="RESERVATION_APPROVE">
      {resources.isPending ? <Loading /> : null}
      {resources.error ? <ErrorText>{messageOf(resources.error)}</ErrorText> : null}
      {resources.data && !resource ? <Empty title="볼 수 없는 공간이에요">지워진 공간일 수 있어요.</Empty> : null}
      {resource ? <MaintenanceForm clubId={clubId} resource={resource} /> : null}
    </ManageScreen>
  );
}

function MaintenanceForm({ clubId, resource }: { clubId: string; resource: Resource }) {
  const today = todaySeoul();
  // 저장하고 나가는 사이 목록이 다시 읽혀도 글이 바뀌지 않게 처음 값을 잡아 둔다
  const [current] = useState(resource.maintenance);
  const save = useSaveMaintenance(clubId, resource.resourceId);
  const [reason, setReason] = useState(current?.reason ?? '');
  const [endsOn, setEndsOn] = useState(current?.endsOn ?? today);
  const overlaps = useOverlapConfirm();
  // 켜면 다음 정시부터, 이미 켰으면 켠 때부터 끝나는 날 밤 12시까지
  const pending = usePendingOverlaps(clubId, true, resource.resourceId, current?.startsAt ?? toIso(today, hourNow() + 1), toIso(addDays(endsOn, 1), 0));

  const submit = async (ids: string[]) => {
    try {
      await save.mutateAsync({ reason: reason.trim(), endsOn, cancelReservationIds: overlaps.confirm(ids) });
      notify(current ? '점검을 고쳤어요' : '점검을 켰어요', `${dayLabel(endsOn)}까지`);
      router.back();
    } catch (e) {
      overlaps.show(overlapsOf(e));
    }
  };

  return (
    <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
      <View style={{ gap: space.sm }}>
        <Title>{resource.name}</Title>
        <Sub>{current ? '점검은 끊기지 않고 이유와 끝나는 날만 바뀌어요.' : '다음 정시부터 끝나는 날 밤 12시까지 예약할 수 없어요.'}</Sub>
      </View>
      <Field label="이유" value={reason} onChangeText={setReason} maxLength={50} placeholder="바닥 공사" hint={PUBLIC_HINT} />
      <SheetRow label="끝나는 날" value={dayLabel(endsOn)}>
        <DateHourPicker
          label="끝나는 날"
          date={endsOn}
          minDate={today}
          maxDate={addDays(today, MAX_DAYS)}
          onChange={(date) => {
            setEndsOn(date);
            overlaps.reset();
            save.reset();
          }}
        />
      </SheetRow>
      <PendingOverlaps pending={pending} />
      {overlaps.items.length ? (
        <Overlaps items={overlaps.items} what={current ? '저장하기' : '점검 켜기'} busy={save.isPending} onConfirm={submit} />
      ) : (
        <>
          <ErrorText>{save.error ? messageOf(save.error) : undefined}</ErrorText>
          <Button label={current ? '저장하기' : '점검 켜기'} disabled={!reason.trim()} busy={save.isPending} onPress={() => submit([])} />
        </>
      )}
    </ScrollView>
  );
}
