import { useLocalSearchParams } from 'expo-router';
import { useCallback, useState } from 'react';
import { ScrollView } from 'react-native';
import { PhotoField, usePhotos } from '../../../../../PhotoField';
import { messageOf } from '../../../../../api/errors';
import { uploadPhoto, type PickedPhoto } from '../../../../../photo';
import { useReservation, useWriteReturn, type ReservationDetail } from '../../../../../reservation/api';
import { rangeLabel } from '../../../../../reservation/seoul';
import { Finished } from '../../../../../ui/blocks';
import { Button, ErrorState, ErrorText, Field, Header, Loading, Note, Row, Screen, goBackOr } from '../../../../../ui/kit';
import { useFormScroll } from '../../../../../ui/keyboard';
import { useConfirmLeave } from '../../../../../ui/leave';
import { space } from '../../../../../ui/tokens';

/** 사용 후 기록 남기기 · 고치기. 담당자가 끝난 뒤 24시간 안에 (서버가 다시 본다) */
export default function ReturnScreen() {
  const { clubId, reservationId } = useLocalSearchParams<{ clubId: string; reservationId: string }>();
  const detail = useReservation(clubId, reservationId);
  // 쓰는 사이 기간이 지나거나 확인돼도 쓰던 화면을 치우지 않고, 저장할 때 서버가 알려 준다
  const [opened, setOpened] = useState<ReservationDetail>();
  if (!opened && detail.isFetchedAfterMount && detail.data?.returnWritable) setOpened(detail.data);
  if (opened) return <Form clubId={clubId} detail={opened} />;
  // 다시 읽는 중(isFetching)으로 보면 창을 오갈 때마다 로딩으로 돌아간다
  if (!detail.isFetchedAfterMount) return <Loading />;
  return (
    <Screen>
      <Header title="사용 후 기록" onBack={() => goBackOr(`/clubs/${clubId}/reservations/${reservationId}`)} />
      {detail.data ? (
        <Finished icon="clock" title="지금은 기록을 남길 수 없어요">담당자가 예약이 끝난 뒤 24시간 안에, 운영진이 확인하기 전까지 남길 수 있어요.</Finished>
      ) : (
        <ErrorState message={messageOf(detail.error)} onRetry={() => void detail.refetch()} />
      )}
    </Screen>
  );
}

function Form({ clubId, detail }: { clubId: string; detail: ReservationDetail }) {
  const { reservation: r, resourceName, returnRecord } = detail;
  const write = useWriteReturn(clubId);
  const [message, setMessage] = useState(returnRecord?.message ?? '');
  const upload = useCallback((photo: PickedPhoto) => uploadPhoto(photo, 'CLUB_ITEM', clubId), [clubId]);
  const photos = usePhotos(returnRecord?.photos, upload);
  const photoKeys = photos.items.map((p) => p.key).join();
  const [firstPhotos] = useState(photoKeys);
  const [error, setError] = useState<string>();
  const scroll = useFormScroll();
  const leave = useConfirmLeave(message !== (returnRecord?.message ?? '') || photoKeys !== firstPhotos);

  const submit = async () => {
    if (photos.failed) {
      setError('올리지 못한 사진이 있어요. 다시 올리거나 빼 주세요.');
      return;
    }
    setError(undefined);
    try {
      await write.mutateAsync({ reservationId: r.reservationId, body: { message: message.trim() || undefined, photoIds: photos.ids } });
      leave(() => goBackOr(`/clubs/${clubId}/reservations/${r.reservationId}`));
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <Screen
      footer={
        scroll.typing ? undefined : (
          <>
            <ErrorText>{error}</ErrorText>
            <Button
              label={photos.pending ? '사진을 올리는 중이에요' : '기록 저장하기'}
              onPress={submit}
              busy={write.isPending}
              disabled={photos.pending || (!message.trim() && !photos.items.length)}
            />
          </>
        )
      }
    >
      <Header title="사용 후 기록" onBack={() => goBackOr(`/clubs/${clubId}/reservations/${r.reservationId}`)} />
      <ScrollView {...scroll.scrollProps} keyboardDismissMode="on-drag" keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <Row title={resourceName} sub={rangeLabel(r.startsAt, r.endsAt)} />
        <PhotoField low photos={photos} name="사진" />
        <Field onFocus={scroll.onFocus} label="메시지 (선택)" value={message} onChangeText={setMessage} maxLength={500} multiline placeholder="정리한 상태나 고장 난 곳을 적어 주세요" />
        <Note>사진이나 메시지 중 하나만 있어도 돼요. 나와 예약을 승인하는 운영진만 볼 수 있고, 예약이 끝난 날부터 90일 뒤 지워져요.</Note>
      </ScrollView>
    </Screen>
  );
}
