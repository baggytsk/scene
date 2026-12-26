import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useApplicationForm, useEvent, useSaveForm, type ApplicationForm, type BankAccount, type EventDetail, type FormRequest } from '../../../event/api';
import { useEventCreation } from '../../../event/creation';
import { priceLabel } from '../../../event/codes';
import { DateTimeField } from '../../../event/DateTimeField';
import { commonQuestions, templateOf } from '../../../event/formTemplates';
import { QuestionSheet, TicketSheet, type QuestionDraft, type TicketDraft } from '../../../event/TicketSheet';
import { askAfterAction } from '../../../notification/push';
import { label as timeText } from '../../../reservation/seoul';
import { Button, Card, CardSub, Chip, Empty, ErrorState, ErrorText, Field, Header, InfoRow, Loading, Row, RowNote, Screen, Section, SheetRow, Sub, SwitchRow, Text, goBackOr, notify } from '../../../ui/kit';
import { useFormScroll } from '../../../ui/keyboard';
import { useConfirmLeave } from '../../../ui/leave';
import { space, type } from '../../../ui/tokens';

const MAX_TICKETS = 20;
const MAX_QUESTIONS = 30;
const DAY = 24 * 3600_000;

/** S-26 신청 양식 만들기 · 고치기 */
export default function ApplicationFormScreen() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const event = useEvent(eventId);
  const form = useApplicationForm(eventId, !!event.data?.manage?.manageable);
  const creation = useEventCreation();
  const e = event.data;
  if (event.isPending || creation.isPending || (e?.manage?.manageable && form.isPending)) return <Loading />;
  const error = event.error ?? form.error;
  const over = e && (e.status === 'CANCELED' || Date.parse(e.endsAt) <= Date.now());
  if (!e?.manage?.manageable || !form.data?.manage || over) {
    const broken = error && !(error instanceof ApiError && error.problem.status < 500);
    return (
      <Screen>
        <Header title="신청 양식" onBack={() => goBackOr(`/events/${eventId}/manage`)} />
        {broken ? (
          <ErrorState message={messageOf(error)} onRetry={() => void (event.error ? event.refetch() : form.refetch())} />
        ) : (
          <Empty title={over ? '취소됐거나 끝난 행사라 고칠 수 없어요' : '관리할 수 없는 행사예요'} />
        )}
      </Screen>
    );
  }
  const seatsOnly = creation.off && !e.source;
  if (seatsOnly && (e.status !== 'PUBLISHED' || isBlank(form.data))) {
    return (
      <Screen>
        <Header title="신청 양식" onBack={() => goBackOr(`/events/${eventId}/manage`)} />
        <Empty title="지금은 신청 양식을 새로 만들 수 없어요" />
      </Screen>
    );
  }
  return <Editor event={e} form={form.data} seatsOnly={seatsOnly} />;
}

type Draft = {
  tickets: TicketDraft[];
  questions: QuestionDraft[];
  collectContact: boolean;
  collectAffiliation: boolean;
  closesAt?: string;
  bank: BankAccount;
};

let sequence = 0;
const newKey = () => `new-${++sequence}`;
const NO_BANK: BankAccount = { bankName: '', accountNumber: '', accountHolder: '' };

const isBlank = (f: ApplicationForm) => f.tickets.length === 0 && f.questions.length === 0 && !f.closesAt && !f.bankAccount && !f.collectContact && !f.collectAffiliation;

function draftOf(event: EventDetail, form: ApplicationForm): Draft {
  if (isBlank(form)) {
    const t = templateOf(event);
    return {
      tickets: t.tickets.map((name) => ({ key: newKey(), name, price: event.paid ? undefined : 0, applied: 0 })),
      questions: t.questions.map((q) => ({ key: newKey(), kind: q.kind, label: q.label, options: q.options ?? [], required: q.required })),
      collectContact: true,
      collectAffiliation: false,
      bank: NO_BANK,
    };
  }
  return {
    tickets: form.tickets.map((t) => ({ key: t.ticketId, ticketId: t.ticketId, name: t.name, price: t.price, capacity: t.capacity ?? undefined, applied: t.appliedCount ?? 0 })),
    questions: form.questions.map((q) => ({ key: q.questionId, ...q })),
    collectContact: form.collectContact,
    collectAffiliation: form.collectAffiliation,
    closesAt: form.closesAt ?? undefined,
    bank: form.bankAccount ?? NO_BANK,
  };
}

type Errors = Partial<Record<'tickets' | 'questions' | 'closesAt' | 'bankAccount' | 'form', string>>;

/** seatsOnly: 만들기를 꺼 둔 때라 정원과 마감만 바꿀 수 있다 (서버가 막는다) */
function Editor({ event, form, seatsOnly }: { event: EventDetail; form: ApplicationForm; seatsOnly: boolean }) {
  // 열 때의 양식을 붙잡아 둔다 (뒤에서 새로 읽혀도 남의 수정을 모르고 덮어쓰지 않게)
  const [opened, setOpened] = useState(form);
  const [first] = useState(() => isBlank(form));
  const me = useMe();
  const latest = useApplicationForm(event.eventId);
  const save = useSaveForm(event.eventId);
  const [draft, setDraft] = useState(() => draftOf(event, form));
  const [dirty, setDirty] = useState(false);
  const [errors, setErrors] = useState<Errors>({});
  const [ticket, setTicket] = useState<TicketDraft | null>(null);
  const [question, setQuestion] = useState<QuestionDraft | null>(null);
  const scroll = useFormScroll();
  const leave = useConfirmLeave(dirty);

  const locked = seatsOnly || opened.manage!.hasApplicants;
  // 공개 뒤에는 있던 계좌를 서비스 관리자만 바꾼다. 처음 넣기는 된다
  const accountLocked = event.status === 'PUBLISHED' && !!opened.bankAccount && !me.data?.serviceAdmin;
  const charges = draft.tickets.some((t) => (t.price ?? 0) > 0);

  const set = (change: Partial<Draft>) => {
    setDirty(true);
    setDraft((d) => ({ ...d, ...change }));
    setErrors({});
  };
  const put = <T extends { key: string }>(list: T[], item: T) => (list.some((x) => x.key === item.key) ? list.map((x) => (x.key === item.key ? item : x)) : [...list, item]);

  const check = (): Errors => {
    const found: Errors = {};
    if (draft.tickets.length === 0) found.tickets = '신청 종류를 하나 이상 만들어 주세요';
    else if (draft.tickets.some((t) => t.price === undefined)) found.tickets = '가격을 정하지 않은 종류가 있어요. 눌러서 적어 주세요';
    if (draft.closesAt && Date.parse(draft.closesAt) > Date.parse(event.startsAt)) found.closesAt = '마감은 행사 시작보다 앞이어야 해요';
    const parts = Object.values(draft.bank).map((v) => v.trim());
    if (charges ? !parts.every(Boolean) : parts.some(Boolean) && !parts.every(Boolean)) found.bankAccount = '은행, 계좌번호, 예금주를 모두 적어 주세요';
    else if (parts[1] && !/^[0-9-]+$/.test(draft.bank.accountNumber.trim())) found.bankAccount = '계좌번호는 숫자와 -만 쓸 수 있어요';
    return found;
  };

  const submit = async () => {
    const found = check();
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    const bank = { bankName: draft.bank.bankName.trim(), accountNumber: draft.bank.accountNumber.trim(), accountHolder: draft.bank.accountHolder.trim() };
    const body: FormRequest = {
      version: opened.manage!.version,
      closesAt: draft.closesAt,
      collectContact: draft.collectContact,
      collectAffiliation: draft.collectAffiliation,
      tickets: draft.tickets.map((t) => ({ ticketId: t.ticketId, name: t.name, price: t.price!, capacity: t.capacity })),
      questions: draft.questions.map((q) => ({ questionId: q.questionId, kind: q.kind, label: q.label, options: q.options, required: q.required })),
      bankAccount: bank.bankName ? bank : undefined,
    };
    try {
      await save.mutateAsync(body);
      notify('신청 양식을 저장했어요', event.status === 'PUBLISHED' ? undefined : '행사가 공개되면 신청을 받을 수 있어요.');
      leave(() => {
        goBackOr(`/events/${event.eventId}/manage`);
        // 등록하며 바로 이리로 왔으므로 검수 결과 알림은 여기서 묻는다
        if (event.status === 'REVIEW') void askAfterAction();
      });
    } catch (e) {
      const code = e instanceof ApiError ? e.code : undefined;
      if (code === 'EVENT_STALE') {
        const fresh = await latest.refetch();
        if (fresh.data?.manage) setOpened(fresh.data);
        setErrors({ form: '그사이 다른 사람이 이 행사를 고쳤어요. 저장을 한 번 더 누르면 지금 쓴 내용으로 덮어써요.' });
      } else if (code === 'FORM_LOCKED') {
        const fresh = await latest.refetch();
        if (fresh.data?.manage) setOpened(fresh.data);
        setErrors({ form: '그사이 신청한 사람이 생겨 가격, 질문, 받을 정보는 바꿀 수 없어요. 나갔다가 다시 열어 주세요.' });
      } else {
        const next: Errors = {};
        for (const { field, reason } of (e instanceof ApiError && e.problem.errors) || []) {
          next[field.replace(/[.[].*$/, '') as keyof Errors] = reason;
        }
        setErrors(['tickets', 'questions', 'closesAt', 'bankAccount'].some((k) => k in next) ? next : { form: messageOf(e) });
      }
    }
  };

  const basics = ['실명', draft.collectContact && '연락처', draft.collectAffiliation && '소속 동아리'].filter(Boolean).join(', ');
  const asked = new Set(draft.questions.map((q) => q.label));
  const problems = Object.values(errors).filter(Boolean).length;
  return (
    <Screen
      footer={
        scroll.typing ? undefined : (
          <>
            <ErrorText>{errors.form ?? (problems ? '확인할 곳이 있어요' : undefined)}</ErrorText>
            <Button label="저장하기" onPress={submit} busy={save.isPending} />
          </>
        )
      }
    >
      <Header title="신청 양식" onBack={() => goBackOr(`/events/${event.eventId}/manage`)} />
      <ScrollView {...scroll.scrollProps} keyboardDismissMode="on-drag" keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.sm, paddingBottom: space.xxl }}>
        {first ? <Sub>행사 형태에 맞춘 예시를 채워 뒀어요. 필요한 만큼 고쳐 주세요.</Sub> : null}
        {locked ? (
          <Card>
            <Text style={type.bodyStrong}>{seatsOnly ? '지금은 정원과 마감만 바꿀 수 있어요' : '신청한 사람이 있어요'}</Text>
            <CardSub>{seatsOnly ? '종류, 가격, 질문, 받을 정보를 바꿔야 하면 SCENE에 문의해 주세요.' : '가격, 질문, 받을 정보는 바꿀 수 없어요. 종류를 더하거나 정원, 마감을 바꾸는 것은 돼요.'}</CardSub>
          </Card>
        ) : null}
        <View>
          <Section title="신청 종류" />
          {draft.tickets.map((t) => (
            <Row
              key={t.key}
              title={t.name}
              sub={`${t.price === undefined ? '가격을 정해 주세요' : priceLabel(t.price)}, ${t.capacity ? `정원 ${t.capacity}명` : '정원 제한 없음'}`}
              right={<RowNote>수정</RowNote>}
              onPress={() => setTicket(t)}
            />
          ))}
          {!seatsOnly && draft.tickets.length < MAX_TICKETS ? <Button variant="plain" label="종류 추가하기" onPress={() => setTicket({ key: newKey(), name: '', price: event.paid ? undefined : 0, applied: 0 })} /> : null}
          <ErrorText>{errors.tickets}</ErrorText>
        </View>
        <View>
          <Section title="받을 정보" />
          {locked ? (
            <InfoRow label="기본 정보" value={basics} />
          ) : (
            <SheetRow label="기본 정보" value={basics}>
              <View>
                <SwitchRow label="연락처" value={draft.collectContact} onChange={(collectContact) => set({ collectContact })} />
                <SwitchRow label="소속 동아리" value={draft.collectAffiliation} onChange={(collectAffiliation) => set({ collectAffiliation })} />
              </View>
              <Sub>실명은 늘 받아요</Sub>
            </SheetRow>
          )}
          {event.paid || opened.bankAccount ? (
            accountLocked ? (
              <>
                <InfoRow label="입금 계좌" value={`${draft.bank.bankName} ${draft.bank.accountNumber}\n${draft.bank.accountHolder}`} />
                <Sub>공개된 행사의 계좌는 직접 바꿀 수 없어요. 바꿔야 하면 SCENE에 문의해 주세요.</Sub>
              </>
            ) : (
              <SheetRow label="입금 계좌" value={draft.bank.accountNumber.trim() ? '설정됨' : '없음'} error={errors.bankAccount}>
                <Field label="은행" placeholder="예: 국민" value={draft.bank.bankName} onChangeText={(v) => set({ bank: { ...draft.bank, bankName: v } })} maxLength={20} />
                <Field label="계좌번호" value={draft.bank.accountNumber} onChangeText={(v) => set({ bank: { ...draft.bank, accountNumber: v } })} maxLength={30} keyboardType="numbers-and-punctuation" />
                <Field label="예금주" value={draft.bank.accountHolder} onChangeText={(v) => set({ bank: { ...draft.bank, accountHolder: v } })} maxLength={30} />
                <Sub>신청하는 사람에게 보여요. 행사가 공개된 뒤에는 바꿀 수 없으니 꼭 확인해 주세요.</Sub>
              </SheetRow>
            )
          ) : null}
          <SwitchRow label="행사 시작까지 받기" sub={timeText(event.startsAt)} value={!draft.closesAt} onChange={(on) => set({ closesAt: on ? undefined : dayBefore(event.startsAt) })} />
          {draft.closesAt ? <DateTimeField label="신청 마감" value={draft.closesAt} onChange={(closesAt) => set({ closesAt })} error={errors.closesAt} /> : null}
        </View>
        <View>
          <Section title="추가 질문" />
          {draft.questions.length === 0 ? <InfoRow label="질문" value="없음" /> : null}
          {draft.questions.map((q) => (
            <Row
              key={q.key}
              title={q.label}
              sub={`${q.kind === 'CHOICE' ? q.options.join(' / ') : '직접 적기'}, ${q.required ? '필수' : '선택'}`}
              right={locked ? null : <RowNote>수정</RowNote>}
              onPress={locked ? undefined : () => setQuestion(q)}
            />
          ))}
          <ErrorText>{errors.questions}</ErrorText>
          {locked || draft.questions.length >= MAX_QUESTIONS ? null : (
            <>
              <Button variant="plain" label="질문 추가하기" onPress={() => setQuestion({ key: newKey(), kind: 'SHORT', label: '', options: [], required: true })} />
              <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.sm }}>
                {commonQuestions(event)
                  .filter((q) => !asked.has(q.label))
                  .map((q) => (
                    <Chip key={q.label} label={`+ ${q.label}`} onPress={() => set({ questions: [...draft.questions, { key: newKey(), kind: q.kind, label: q.label, options: q.options ?? [], required: q.required }] })} />
                  ))}
              </View>
            </>
          )}
        </View>
      </ScrollView>
      {ticket ? (
        <TicketSheet
          ticket={ticket}
          paid={event.paid}
          locked={locked}
          seatsOnly={seatsOnly}
          onClose={() => setTicket(null)}
          onSave={(t) => {
            set({ tickets: put(draft.tickets, t) });
            setTicket(null);
          }}
          onRemove={
            !seatsOnly && draft.tickets.some((t) => t.key === ticket.key)
              ? () => {
                  set({ tickets: draft.tickets.filter((t) => t.key !== ticket.key) });
                  setTicket(null);
                }
              : undefined
          }
        />
      ) : null}
      {question ? (
        <QuestionSheet
          question={question}
          onClose={() => setQuestion(null)}
          onSave={(q) => {
            set({ questions: put(draft.questions, q) });
            setQuestion(null);
          }}
          onRemove={
            draft.questions.some((q) => q.key === question.key)
              ? () => {
                  set({ questions: draft.questions.filter((q) => q.key !== question.key) });
                  setQuestion(null);
                }
              : undefined
          }
        />
      ) : null}
    </Screen>
  );
}

/** 하루 전 같은 시각. 이미 지났으면 시작 시각 */
function dayBefore(startsAt: string): string {
  const at = Date.parse(startsAt) - DAY;
  return at > Date.now() ? new Date(at).toISOString() : startsAt;
}
