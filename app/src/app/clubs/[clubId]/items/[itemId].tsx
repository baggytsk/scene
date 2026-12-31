import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../../api/errors';
import { myPermissions, useClub, useInvalidateClub } from '../../../../club/api';
import { useBorrow, useItem, type Loan } from '../../../../item/api';
import { MAX_DAYS_AHEAD, MAX_LOAN_DAYS, currentOf, periodOf } from '../../../../item/codes';
import { askAfterAction } from '../../../../notification/push';
import { DateHourPicker } from '../../../../reservation/DateHourPicker';
import { personName } from '../../../../reservation/codes';
import { addDays, monthDay, todaySeoul } from '../../../../reservation/seoul';
import { Finished, InfoBox, KeyValue } from '../../../../ui/blocks';
import { useFormScroll } from '../../../../ui/keyboard';
import { Button, Empty, ErrorState, ErrorText, Field, Header, Loading, Note, Screen, Section, Sub, Text, Title, goBackOr } from '../../../../ui/kit';
import { useWebOver } from '../../../../ui/table';
import { color, radius, space, type } from '../../../../ui/tokens';

/** 물품 하나 · 대여 신청: 빌리는 날과 반납하는 날 */
export default function ItemScreen() {
  const { clubId, itemId } = useLocalSearchParams<{ clubId: string; itemId: string }>();
  const club = useClub(clubId);
  const detail = useItem(clubId, itemId);
  const borrow = useBorrow(clubId, itemId);
  const invalidate = useInvalidateClub();
  const scroll = useFormScroll();
  const today = todaySeoul();
  const [pickedStart, setStartsOn] = useState(today);
  const [pickedReturn, setReturnsOn] = useState(today);
  const [memo, setMemo] = useState('');
  const [done, setDone] = useState<Loan>();
  /** 물품 안내 옆에 신청 칸을 나란히 */
  const columns = useWebOver();

  if (club.isPending || detail.isPending) return <Loading />;
  const toList = () => goBackOr(`/clubs/${clubId}/items`);

  if (!detail.data) {
    const gone = detail.error instanceof ApiError && (detail.error.problem.status === 403 || detail.error.problem.status === 404);
    return (
      <Screen narrow>
        <Header title="물품 예약" />
        {gone ? <Empty title="볼 수 없는 물품이에요">지워졌거나 볼 수 있는 권한이 없어요.</Empty> : <ErrorState message={messageOf(detail.error)} onRetry={() => void detail.refetch()} />}
      </Screen>
    );
  }

  const { item, reservations } = detail.data;
  if (done) {
    const confirmed = done.state !== 'PENDING';
    return (
      <Screen narrow
        footer={
          <>
            <Button variant="plain" label="물품 목록으로" onPress={toList} />
            <Button label="내 대여 보기" onPress={() => router.replace(`/clubs/${clubId}/items/loans/${done.reservationId}`)} />
          </>
        }
      >
        <Finished title={confirmed ? '대여 예약이 확정됐어요' : '대여를 신청했어요'}>
          {`${item.name}, ${periodOf(done)}\n${confirmed ? '다 쓰면 반납하기를 눌러 주세요.' : '운영진이 승인하면 알림으로 알려드릴게요.'}`}
        </Finished>
      </Screen>
    );
  }

  const perms = myPermissions(club.data);
  const canBorrow = perms.has('RESERVATION_CREATE');
  const auto = perms.has('RESERVATION_APPROVE') || item.approvalMode === 'AUTO';
  // 늦은 물품은 아직 돌아오지 않았다: 오늘은 빌릴 수 없다
  const late = !!item.current?.overdue;
  const first = late ? addDays(today, 1) : today;
  const startsOn = pickedStart < first ? first : pickedStart;
  const returnsOn = pickedReturn < startsOn ? startsOn : pickedReturn;
  // 대기는 날짜를 막지 않는다. 먼저 승인된 쪽이 확정된다
  const taken = reservations.filter((r) => r.state !== 'PENDING' && r.returnsOn >= today);
  const clash = taken.find((r) => r.startsOn <= returnsOn && r.returnsOn >= startsOn);

  const places = [
    { label: '보관 장소', value: item.storagePlace },
    { label: '대여 장소', value: item.pickupPlace },
  ].flatMap(({ label, value }) => (value ? [{ label, value }] : []));

  const pickStart = (date: string) => {
    setStartsOn(date);
    const last = addDays(date, MAX_LOAN_DAYS - 1);
    setReturnsOn((now) => (now < date ? date : now > last ? last : now));
  };
  const submit = async () => {
    try {
      setDone(await borrow.mutateAsync({ startsOn, returnsOn, memo: memo.trim() || undefined }));
      void askAfterAction();
    } catch (e) {
      // 그사이 다른 예약이 잡혔을 수 있다: 잡힌 날짜를 다시 읽는다
      if (e instanceof ApiError && (e.problem.status === 409 || e.problem.status === 400)) {
        void invalidate(clubId);
      }
    }
  };

  const button = canBorrow ? <Button label={auto ? '예약하기' : '대여 신청하기'} disabled={!!clash} busy={borrow.isPending} onPress={submit} /> : undefined;

  return (
    <Screen narrow={!columns} footer={columns ? undefined : button}>
      <Header title="물품 예약" />
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
        <View style={columns ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : { gap: space.lg }}>
        <View style={[{ gap: space.lg }, columns && { flex: 1, minWidth: 0 }]}>
        <View style={{ gap: space.sm }}>
          <Title>{item.name}</Title>
          {item.current ? <Sub>{currentOf(item)}</Sub> : null}
        </View>
        {item.notice ? (
          <Text selectable style={[type.prose, { color: color.sub }]}>
            {item.notice}
          </Text>
        ) : null}
        {places.length ? <InfoBox items={places} /> : null}
        {taken.length ? (
          <View>
            <Section title="이미 예약된 날짜" />
            {taken.map((r) => (
              <KeyValue key={r.reservationId} label={r.mine ? '나' : r.borrower ? personName(r.borrower) : '예약됨'} value={periodOf(r)} />
            ))}
          </View>
        ) : null}
        </View>
        {canBorrow ? (
          <View style={columns ? { width: 360, gap: space.lg, padding: space.lg, borderWidth: 1, borderColor: color.line, borderRadius: radius.md } : { gap: space.lg }}>
            <DateHourPicker label="빌리는 날" date={startsOn} minDate={first} maxDate={addDays(today, MAX_DAYS_AHEAD)} onChange={pickStart} />
            <DateHourPicker label="반납하는 날" date={returnsOn} minDate={startsOn} maxDate={addDays(startsOn, MAX_LOAN_DAYS - 1)} onChange={setReturnsOn} />
            <KeyValue label="대여 기간" value={periodOf({ startsOn, returnsOn })} />
            {late ? <Note>아직 반납되지 않아 오늘은 빌릴 수 없어요. 내일부터 고를 수 있어요.</Note> : null}
            {clash ? <ErrorText>{`${periodOf(clash)}에 이미 예약돼 있어요. 다른 날짜를 골라 주세요.`}</ErrorText> : null}
            <Field label="사용 목적 (선택)" value={memo} onChangeText={setMemo} maxLength={100} placeholder="버스킹" onFocus={scroll.onFocus} />
            <Note>{`${auto ? '바로 확정돼요.' : '운영진이 승인하면 알림으로 알려드려요.'} ${monthDay(returnsOn)}까지 쓰고, 돌려놓은 뒤 반납하기를 눌러 주세요. 한 번에 ${MAX_LOAN_DAYS}일까지 빌릴 수 있어요.`}</Note>
            {borrow.error && !clash ? <ErrorText>{messageOf(borrow.error)}</ErrorText> : null}
            {columns ? button : null}
          </View>
        ) : null}
        </View>
      </ScrollView>
    </Screen>
  );
}
