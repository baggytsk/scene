import { useState } from 'react';
import { View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { REGIONS } from '../club/codes';
import { eventRangeLabel } from '../reservation/seoul';
import { Button, Card, CardSub, Chip, ErrorText, Field, Label, Text, confirm, notify } from '../ui/kit';
import { space, type } from '../ui/tokens';
import { useApplicationForm, useDecideReview, type EventDetail, type EventFields } from './api';
import { APPLY_METHODS, priceLabel } from './codes';

type Review = NonNullable<NonNullable<EventDetail['manage']>['review']>;

const REASONS = ['정보 부족', '일시, 장소 불명확', '중복 행사'];
const OTHER = '기타';
const MAX_REASON = 500;

type Props = { event: EventDetail; review: Review; onDone: () => void };

/** S-61 승인 · 반려 (서비스 관리자). 화면에 보이던 판을 보내므로 그사이 바뀌면 서버가 409로 막는다 */
function useDecide({ review, onDone }: Props) {
  const decide = useDecideReview();
  const run = async (reject?: string) => {
    try {
      await decide.mutateAsync({ reviewId: review.reviewId, version: review.version, reason: reject });
      notify(reject === undefined ? '승인했어요' : '반려했어요');
      onDone();
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      if (code === 'REVIEW_STALE') {
        notify('내용이 바뀌었어요', '새 내용을 불러왔어요. 다시 확인해 주세요.');
      } else if (code === 'REVIEW_ALREADY_DONE') {
        const done = (e as ApiError).problem as { reviewer?: string; result?: string };
        notify('이미 처리된 검수예요', `${done.reviewer ? `${done.reviewer}님이 ` : ''}${done.result === 'APPROVED' ? '승인' : done.result === 'REJECTED' ? '반려' : '종료'}했어요.`);
        onDone();
      } else {
        notify('처리하지 못했어요', e instanceof ApiError ? (e.fieldError('startsAt') ?? messageOf(e)) : messageOf(e));
      }
    }
  };
  return { run, busy: decide.isPending };
}

/** 화면 아래 승인하기 */
export function ApproveBar(props: Props) {
  const { event, review } = props;
  const { run, busy } = useDecide(props);
  if (Date.parse(event.endsAt) <= Date.now()) return <ErrorText>끝난 행사라 반려만 할 수 있어요</ErrorText>;
  const approve = async () => {
    if (await confirm('승인할까요?', review.kind === 'CHANGE' ? '바뀐 내용이 바로 공개돼요.' : '행사가 바로 공개돼요.', '승인', 'primary')) {
      await run();
    }
  };
  return <Button label="승인하기" onPress={approve} busy={busy} />;
}

/** 본문 끝의 계좌 확인 · 반려 사유 */
export function RejectBox(props: Props) {
  const { event } = props;
  const { run, busy } = useDecide(props);
  const [picked, setPicked] = useState<string | null>(null);
  const [text, setText] = useState('');
  const reason = [picked === OTHER ? '' : picked, text.trim()].filter(Boolean).join(': ');
  const reject = async () => {
    if (await confirm('반려할까요?', `등록한 사람에게 사유를 보내요. ${reason}`, '반려하기')) {
      await run(reason);
    }
  };
  return (
    <View style={{ gap: space.md }}>
      {event.paid && event.manage?.form.applyMethod === 'IN_APP' ? <AccountCheck eventId={event.eventId} /> : null}
      <Label>반려할 때 사유</Label>
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.sm }}>
        {[...REASONS, OTHER].map((r) => (
          <Chip key={r} label={r} on={picked === r} onPress={() => setPicked(picked === r ? null : r)} />
        ))}
      </View>
      {picked ? <Field label={picked === OTHER ? '사유' : '덧붙일 말 (선택)'} value={text} onChangeText={setText} maxLength={MAX_REASON - 20} multiline hint="등록한 사람에게 그대로 보여요" /> : null}
      <Button variant="secondary" label="반려하기" onPress={reject} disabled={!picked || !reason} busy={busy} />
    </View>
  );
}

/** 유료 · 앱 안 신청이면 승인하기 전에 돈이 갈 곳을 본다. 공개 뒤 처음 넣는 계좌는 검수를 거치지 않는다 */
function AccountCheck({ eventId }: { eventId: string }) {
  const form = useApplicationForm(eventId);
  if (form.isPending) return null;
  const bank = form.data?.bankAccount;
  const fees = form.data?.tickets.map((t) => `${t.name} ${priceLabel(t.price)}`).join(', ');
  return (
    <Card>
      <Text style={type.bodyStrong}>입금 계좌</Text>
      {!form.data ? (
        <ErrorText>계좌를 불러오지 못했어요. 다시 열어 확인해 주세요.</ErrorText>
      ) : bank ? (
        <>
          <Text>{`${bank.bankName} ${bank.accountNumber}, ${bank.accountHolder}`}</Text>
          {fees ? <CardSub>{fees}</CardSub> : null}
        </>
      ) : (
        <ErrorText>계좌가 아직 없어요. 승인하면 검수 없이 넣을 수 있어요.</ErrorText>
      )}
    </Card>
  );
}

const FIELDS: { label: string; of: (f: EventFields) => string }[] = [
  { label: '일시', of: (f) => eventRangeLabel(f.startsAt, f.endsAt) },
  { label: '장소', of: (f) => `${REGIONS[f.region]} ${f.placeName}` },
  { label: '주소', of: (f) => f.address },
  { label: '신청 방식', of: (f) => `${APPLY_METHODS[f.applyMethod]}${f.onsiteAlso ? ', 현장도 가능' : ''}` },
  { label: '신청 링크', of: (f) => f.externalUrl ?? '없음' },
];

/** 수정본에서 바뀐 칸만 전 → 뒤 */
export function ChangeCard({ before, after, title }: { before: EventFields; after: EventFields; title: string }) {
  const changed = FIELDS.filter((f) => f.of(before) !== f.of(after));
  return (
    <Card>
      <Text style={type.bodyStrong}>{title}</Text>
      {changed.map((f) => (
        <View key={f.label} style={{ paddingTop: space.sm }}>
          <CardSub>{f.label}</CardSub>
          <Text>{`${f.of(before)} → ${f.of(after)}`}</Text>
        </View>
      ))}
    </Card>
  );
}
