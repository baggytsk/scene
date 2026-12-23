import { View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { REGIONS } from '../club/codes';
import { eventRangeLabel } from '../reservation/seoul';
import { Button, Card, CardSub, ErrorText, Note, Text, confirm, notify } from '../ui/kit';
import { ReasonScreen } from '../ui/ReasonScreen';
import { space, type } from '../ui/tokens';
import { useApplicationForm, useDecideReview, type EventDetail, type EventFields } from './api';
import { APPLY_METHODS, priceLabel } from './codes';

type Review = NonNullable<NonNullable<EventDetail['manage']>['review']>;

const REASONS = ['정보 부족', '일시, 장소 불명확', '중복 행사', '계좌 확인 필요'];
const MAX_REASON = 500;

type Props = { event: EventDetail; review: Review; onDone: () => void };

/** S-61 승인 · 반려 (서비스 관리자). 화면에 보이던 판을 보내므로 그사이 바뀌면 서버가 409로 막는다 */
function useDecide({ review, onDone }: Props) {
  const decide = useDecideReview();
  const run = async (reject?: string, leave = (go: () => void) => go()) => {
    try {
      await decide.mutateAsync({ reviewId: review.reviewId, version: review.version, reason: reject });
      notify(reject === undefined ? '승인했어요' : '반려했어요');
      leave(onDone);
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      if (code === 'REVIEW_STALE') {
        notify('내용이 바뀌었어요', '새 내용을 불러왔어요. 다시 확인해 주세요.');
      } else if (code === 'REVIEW_ALREADY_DONE') {
        const done = (e as ApiError).problem as { reviewer?: string; result?: string };
        notify('이미 처리된 검수예요', `${done.reviewer ? `${done.reviewer}님이 ` : ''}${done.result === 'APPROVED' ? '승인' : done.result === 'REJECTED' ? '반려' : '종료'}했어요.`);
        leave(onDone);
      } else {
        notify('처리하지 못했어요', e instanceof ApiError ? (e.fieldError('startsAt') ?? messageOf(e)) : messageOf(e));
      }
    }
  };
  return { run, busy: decide.isPending };
}

/** 화면 아래 승인하기 · 반려 사유 고르기 */
export function ApproveBar({ onReject, ...props }: Props & { onReject: () => void }) {
  const { event, review } = props;
  const { run, busy } = useDecide(props);
  const reject = <Button variant="plain" label="반려 사유 고르기" onPress={onReject} />;
  if (Date.parse(event.endsAt) <= Date.now()) {
    return (
      <>
        <Note>끝난 행사라 반려만 할 수 있어요</Note>
        {reject}
      </>
    );
  }
  const approve = async () => {
    if (await confirm('승인할까요?', review.kind === 'CHANGE' ? '바뀐 내용이 바로 공개돼요.' : '행사가 바로 공개돼요.', '승인하기', 'primary')) {
      await run();
    }
  };
  return (
    <>
      {reject}
      <Button label="승인하고 공개하기" onPress={approve} busy={busy} />
    </>
  );
}

/** S-62 반려 사유 */
export function RejectReview({ onBack, ...props }: Props & { onBack: () => void }) {
  const { run, busy } = useDecide(props);
  return (
    <ReasonScreen
      heading="반려 사유"
      title="왜 반려하나요?"
      sub="등록자에게 사유가 그대로 전달돼요."
      reasons={REASONS}
      placeholder="고칠 부분을 적어주세요"
      maxLength={MAX_REASON}
      submitLabel="반려하기"
      busy={busy}
      onBack={onBack}
      onSubmit={(reason, leave) => void run(reason, leave)}
    />
  );
}

/** 유료 · 앱 안 신청이면 승인하기 전에 돈이 갈 곳을 본다. 공개 뒤 처음 넣는 계좌는 검수를 거치지 않는다 */
export function AccountCheck({ eventId }: { eventId: string }) {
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
