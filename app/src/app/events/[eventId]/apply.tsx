import * as Clipboard from 'expo-clipboard';
import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { loginThenReturn } from '../../../auth/returnTo';
import { useMe, useRefreshMe } from '../../../auth/session';
import { useApplicationForm, useApplyEvent, useEvent, type ApplicationForm, type EventDetail, type Ticket } from '../../../event/api';
import { isFull, priceLabel, seatLabel } from '../../../event/codes';
import { askAfterAction } from '../../../notification/push';
import { Badge, Button, Card, CardSub, Check, Chip, Empty, ErrorState, ErrorText, Field, Header, Icon, Label, Loading, Screen, Sub, Text, Title, goBackOr, notify } from '../../../ui/kit';
import { useFormScroll } from '../../../ui/keyboard';
import { color, radius, space, type } from '../../../ui/tokens';

/** S-27 행사 신청 → ST-05 완료 */
export default function ApplyEvent() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const event = useEvent(eventId);
  const form = useApplicationForm(eventId, !!me.data);
  const [paid, setPaid] = useState<boolean | null>(null);
  const back = () => goBackOr(`/events/${eventId}`);

  if (me.isPending || event.isPending || (me.data && form.isPending)) return <Loading />;
  if (paid !== null) {
    return (
      <Screen footer={<Button label="내 신청 보기" onPress={() => router.replace('/me/applications')} />}>
        <Header title="" onBack={back} />
        <View style={{ paddingTop: 96, gap: space.sm }}>
          <View style={{ alignSelf: 'center', width: 72, height: 72, borderRadius: radius.pill, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center', marginBottom: space.lg }}>
            <Icon name="check" size={32} />
          </View>
          <Title>신청이 완료됐어요</Title>
          <Sub>{paid ? '입금 확인은 주최자가 해요. 신청 내역은 마이에서 볼 수 있어요.' : '신청 내역은 마이에서 볼 수 있어요.'}</Sub>
        </View>
      </Screen>
    );
  }
  if (!me.data) {
    return (
      <Screen footer={<Button label="로그인하고 신청하기" onPress={() => loginThenReturn(`/events/${eventId}`)} />}>
        <Header title="행사 신청" onBack={back} />
        <Empty>로그인하면 신청할 수 있어요</Empty>
      </Screen>
    );
  }
  const e = event.data;
  if (!e || !form.data) {
    const error = event.error ?? form.error;
    const gone = error instanceof ApiError && error.problem.status < 500;
    return (
      <Screen>
        <Header title="행사 신청" onBack={back} />
        {gone ? <Empty>신청할 수 없는 행사예요</Empty> : <ErrorState message={messageOf(error)} onRetry={() => void (event.error ? event.refetch() : form.refetch())} />}
      </Screen>
    );
  }
  return <Gate event={e} form={form.data} savedName={me.data.realName} onBack={back} onDone={setPaid} />;
}

type Props = { event: EventDetail; form: ApplicationForm; savedName?: string; onBack: () => void; onDone: (paid: boolean) => void };

/**
 * 신청할 수 있는지는 열 때 한 번만 본다. 입금하러 다녀온 사이 마감 · 정원이 바뀌어 새로 읽혀도
 * 쓰던 폼을 치우지 않는다 (받을지는 서버가 정하고, 폼이 까닭과 환불을 안내한다)
 */
function Gate(props: Props) {
  const { event: e, onBack } = props;
  const [blocked] = useState(() =>
    e.apply?.mine
      ? '이미 신청한 행사예요'
      : e.status === 'PUBLISHED' && e.apply?.state === 'OPEN'
        ? undefined
        : e.apply?.state === 'FULL'
          ? '정원이 모두 찼어요'
          : '지금은 신청을 받지 않아요',
  );
  return blocked ? (
    <Screen footer={<Button variant="secondary" label="행사로 돌아가기" onPress={onBack} />}>
      <Header title="행사 신청" onBack={onBack} />
      <Empty>{blocked}</Empty>
    </Screen>
  ) : (
    <ApplyForm {...props} />
  );
}

type Errors = Partial<Record<'ticketId' | 'realName' | 'contact' | 'affiliation' | 'depositorName' | 'depositConfirmed' | 'answers' | 'agreed' | 'form', string>>;
const FIELDS = ['ticketId', 'realName', 'contact', 'affiliation', 'depositorName', 'depositConfirmed', 'answers', 'agreed'];

function ApplyForm({ event, form, savedName, onBack, onDone }: Props) {
  const apply = useApplyEvent(event.eventId);
  const refreshMe = useRefreshMe();
  const scroll = useFormScroll();
  const open = form.tickets.filter((t) => !isFull(t));
  const [picked, setPicked] = useState<string | undefined>(open.length === 1 ? open[0].ticketId : undefined);
  const [realName, setRealName] = useState('');
  const [contact, setContact] = useState('');
  const [affiliation, setAffiliation] = useState('');
  const [answers, setAnswers] = useState<Record<string, string>>({});
  const [depositor, setDepositor] = useState(savedName ?? '');
  const [deposited, setDeposited] = useState(false);
  const [agreed, setAgreed] = useState(false);
  const [errors, setErrors] = useState<Errors>({});

  const ticket = form.tickets.find((t) => t.ticketId === picked);
  const paid = !!ticket && ticket.price > 0;
  const clear = (key: keyof Errors) => setErrors((e) => ({ ...e, [key]: undefined, form: undefined }));
  const answer = (id: string, value: string) => {
    setAnswers((a) => ({ ...a, [id]: value }));
    clear('answers');
  };

  const submit = async () => {
    const found: Errors = {};
    if (!ticket) found.ticketId = '신청 종류를 골라 주세요';
    if (!savedName && !realName.trim()) found.realName = '실명을 적어 주세요';
    if (form.collectContact && !contact.trim()) found.contact = '연락처를 적어 주세요';
    else if (form.collectContact && !/^[0-9+\- ]+$/.test(contact.trim())) found.contact = '숫자와 + - 만 쓸 수 있어요';
    if (form.collectAffiliation && !affiliation.trim()) found.affiliation = '소속 동아리를 적어 주세요';
    const missing = form.questions.filter((q) => q.required && !answers[q.questionId]?.trim());
    if (missing.length) found.answers = `답이 필요해요: ${missing.map((q) => q.label).join(', ')}`;
    if (paid && !depositor.trim()) found.depositorName = '입금자명을 적어 주세요';
    if (paid && !deposited) found.depositConfirmed = '입금한 다음 눌러 주세요';
    if (!agreed) found.agreed = '동의해야 신청할 수 있어요';
    setErrors(found);
    if (Object.keys(found).length > 0 || !ticket) return;
    try {
      // 받지 않는 칸은 보내지 않는다 (보내면 400)
      await apply.mutateAsync({
        ticketId: ticket.ticketId,
        realName: savedName ? undefined : realName.trim(),
        contact: form.collectContact ? contact.trim() : undefined,
        affiliation: form.collectAffiliation ? affiliation.trim() : undefined,
        depositorName: paid ? depositor.trim() : undefined,
        depositConfirmed: paid ? true : undefined,
        answers: Object.fromEntries(form.questions.map((q) => [q.questionId, answers[q.questionId]?.trim()]).filter(([, v]) => v)),
        agreed: true,
      });
      onDone(paid);
      if (!savedName) void refreshMe();
      void askAfterAction();
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      const refund = paid ? ' 이미 입금했다면 주최자에게 돌려받아야 해요.' : '';
      if (code === 'TICKET_FULL') {
        setPicked(undefined);
        setErrors({ ticketId: `그사이 자리가 찼어요.${refund}` });
        notify('그사이 자리가 찼어요', refund.trim() || undefined);
      } else if (code === 'APPLY_CLOSED' || code === 'EVENT_CANCELED' || code === 'EVENT_NOT_FOUND') {
        notify('신청이 끝났어요', `그사이 신청을 받지 않게 됐어요.${refund}`);
        onBack();
      } else if (code === 'APPLICATION_EXISTS') {
        notify('이미 신청한 행사예요');
        onBack();
      } else if (code === 'APPLY_LIMIT') {
        setErrors({ form: `한 행사에는 세 번까지만 신청할 수 있어요.${refund}` });
      } else if (code === 'REAL_NAME_REQUIRED') {
        setErrors({ realName: messageOf(e) });
      } else {
        const next: Errors = {};
        for (const { field, reason } of (e instanceof ApiError && e.problem.errors) || []) {
          const name = field.replace(/[.[].*$/, '');
          if (FIELDS.includes(name)) next[name as keyof Errors] = reason;
        }
        setErrors(Object.keys(next).length ? next : { form: messageOf(e) });
      }
    }
  };

  const problems = Object.values(errors).some(Boolean);
  return (
    <Screen
      footer={
        scroll.typing ? undefined : (
          <>
            <ErrorText>{errors.form ?? (problems ? '확인할 곳이 있어요' : undefined)}</ErrorText>
            <Button label="신청하기" onPress={submit} busy={apply.isPending} />
          </>
        )
      }
    >
      <Header title="행사 신청" onBack={onBack} />
      <ScrollView {...scroll.scrollProps} keyboardDismissMode="on-drag" keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          {form.tickets.map((t) => (
            <TicketRow
              key={t.ticketId}
              ticket={t}
              on={t.ticketId === picked}
              onPress={() => {
                setPicked(t.ticketId);
                clear('ticketId');
              }}
            />
          ))}
          <ErrorText>{errors.ticketId}</ErrorText>
        </View>
        {savedName ? (
          <Field label="실명" value={savedName} editable={false} />
        ) : (
          <Field onFocus={scroll.onFocus} label="실명" value={realName} onChangeText={(v) => { setRealName(v); clear('realName'); }} error={errors.realName} hint="회원 정보에 저장돼요" autoComplete="name" maxLength={30} />
        )}
        {form.collectContact ? (
          <Field onFocus={scroll.onFocus} label="연락처" placeholder="010-0000-0000" value={contact} onChangeText={(v) => { setContact(v); clear('contact'); }} error={errors.contact} keyboardType="phone-pad" autoComplete="tel" maxLength={30} />
        ) : null}
        {form.collectAffiliation ? (
          <Field onFocus={scroll.onFocus} label="소속 동아리" placeholder="없으면 '없음'" value={affiliation} onChangeText={(v) => { setAffiliation(v); clear('affiliation'); }} error={errors.affiliation} maxLength={50} />
        ) : null}
        {form.questions.map((q) => {
          const name = q.required ? q.label : `${q.label} (선택)`;
          return q.kind === 'CHOICE' ? (
            <View key={q.questionId} style={{ gap: space.sm }}>
              <Label>{name}</Label>
              <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.sm }}>
                {q.options.map((o) => (
                  <Chip key={o} label={o} on={answers[q.questionId] === o} onPress={() => answer(q.questionId, answers[q.questionId] === o ? '' : o)} />
                ))}
              </View>
            </View>
          ) : (
            <Field key={q.questionId} onFocus={scroll.onFocus} label={name} value={answers[q.questionId] ?? ''} onChangeText={(v) => answer(q.questionId, v)} maxLength={200} />
          );
        })}
        <ErrorText>{errors.answers}</ErrorText>
        {paid && form.bankAccount ? (
          <View style={{ gap: space.md }}>
            <Pressable
              accessibilityRole="button"
              accessibilityHint="계좌번호 복사"
              onPress={async () => {
                await Clipboard.setStringAsync(form.bankAccount!.accountNumber);
                notify('계좌번호를 복사했어요', form.bankAccount!.accountNumber);
              }}
              style={{ flexDirection: 'row', alignItems: 'flex-start', gap: space.md, backgroundColor: color.surface, borderRadius: radius.xl, padding: space.xl }}
            >
              <View style={{ flex: 1, gap: space.xs }}>
                <Text style={type.bodyStrong}>{`${form.bankAccount.bankName} ${form.bankAccount.accountNumber}, ${form.bankAccount.accountHolder}`}</Text>
                <CardSub>{`${priceLabel(ticket.price)}을 입금해 주세요`}</CardSub>
              </View>
              <Badge label="복사" />
            </Pressable>
            <Field onFocus={scroll.onFocus} label="입금자명" value={depositor} onChangeText={(v) => { setDepositor(v); clear('depositorName'); }} error={errors.depositorName} maxLength={30} />
            <Check label="입금했습니다" checked={deposited} onToggle={() => { setDeposited(!deposited); clear('depositConfirmed'); }} />
            <ErrorText>{errors.depositConfirmed}</ErrorText>
            <Sub>돈은 주최자에게 바로 가요. 입금 확인과 환불은 주최자가 해요.</Sub>
          </View>
        ) : null}
        <Consent form={form} paid={paid} agreed={agreed} onToggle={() => { setAgreed(!agreed); clear('agreed'); }} />
        <ErrorText>{errors.agreed}</ErrorText>
      </ScrollView>
    </Screen>
  );
}

/**
 * 제3자 제공 동의. 서버의 consent_version '2026-12'에 묶인 문구다 (처리방침 3절과 같은 내용).
 * 뜻이 바뀌게 고치면 서버의 판도 같이 올린다. 항목은 이 행사가 실제로 받는 것만 보인다
 */
function Consent({ form, paid, agreed, onToggle }: { form: ApplicationForm; paid: boolean; agreed: boolean; onToggle: () => void }) {
  const items = ['닉네임', '실명', form.collectContact && '연락처', form.collectAffiliation && '소속', paid && '입금자명', form.questions.length > 0 && '질문의 답'].filter(Boolean).join(' · ');
  return (
    <View style={{ gap: space.sm }}>
      <Check label="개인정보 제3자 제공 동의 (필수)" checked={agreed} onToggle={onToggle} />
      <Card>
        <CardSub>받는 사람: 이 행사의 주최자</CardSub>
        <CardSub>쓰는 곳: 신청 확인 · 행사 운영 · 연락</CardSub>
        <CardSub>{`항목: ${items}`}</CardSub>
        <CardSub>기간: 행사가 끝난 날부터 30일. 주최자가 명단을 파일로 내려받으면 그 파일은 주최자가 관리해요.</CardSub>
        <CardSub>동의하지 않을 수 있지만, 그러면 신청할 수 없어요.</CardSub>
      </Card>
    </View>
  );
}

/** 신청 종류 하나 (라디오 카드) */
function TicketRow({ ticket: t, on, onPress }: { ticket: Ticket; on: boolean; onPress: () => void }) {
  const full = isFull(t);
  return (
    <Pressable
      accessibilityRole="radio"
      accessibilityState={{ checked: on, disabled: full }}
      accessibilityLabel={`${t.name}, ${priceLabel(t.price)}, ${seatLabel(t)}`}
      disabled={full}
      onPress={onPress}
      style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, minHeight: 72, paddingHorizontal: space.lg, paddingVertical: space.md, borderRadius: radius.lg, backgroundColor: on ? color.fill : color.bg, opacity: full ? 0.4 : 1 }}
    >
      <View style={{ width: 24, height: 24, borderRadius: radius.pill, borderWidth: 1.5, borderColor: color.faint, backgroundColor: color.bg, alignItems: 'center', justifyContent: 'center' }}>
        {on ? <View style={{ width: 14, height: 14, borderRadius: radius.pill, backgroundColor: color.primary }} /> : null}
      </View>
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={type.bodyStrong}>{`${t.name}, ${priceLabel(t.price)}`}</Text>
        <Text style={[type.rowSub, { color: color.sub }]}>{seatLabel(t)}</Text>
      </View>
    </Pressable>
  );
}
