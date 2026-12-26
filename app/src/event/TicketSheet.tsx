import { useState } from 'react';
import { View } from 'react-native';
import { Button, Check, Chip, Field, Label, Sheet, Sub } from '../ui/kit';
import { space } from '../ui/tokens';
import type { Question } from './api';

/** 화면에서 고치는 중인 종류 · 질문. key는 화면용, 저장된 것은 서버 ID가 있다 */
export type TicketDraft = { key: string; ticketId?: string; name: string; price?: number; capacity?: number; applied: number };
export type QuestionDraft = { key: string; questionId?: string; kind: Question['kind']; label: string; options: string[]; required: boolean };

const MAX_PRICE = 10_000_000;
const MAX_CAPACITY = 100_000;
export type QuestionLimits = { label: number; minOptions: number; options: number; option: number };
const EVENT_LIMITS: QuestionLimits = { label: 100, minOptions: 1, options: 20, option: 50 };
const digits = (v: string) => v.replace(/\D/g, '');

/** 신청 종류 하나: 이름 · 가격(유료 행사만) · 정원. 신청한 사람이 있으면 가격 · 빼기가 잠긴다 */
export function TicketSheet({ ticket, paid, locked, seatsOnly, onSave, onRemove, onClose }: {
  ticket: TicketDraft;
  paid: boolean;
  locked: boolean;
  /** 정원만 바꿀 수 있다 */
  seatsOnly: boolean;
  onSave: (ticket: TicketDraft) => void;
  onRemove?: () => void;
  onClose: () => void;
}) {
  const [name, setName] = useState(ticket.name);
  const [price, setPrice] = useState(ticket.price === undefined ? '' : String(ticket.price));
  const [capacity, setCapacity] = useState(ticket.capacity == null ? '' : String(ticket.capacity));
  const [errors, setErrors] = useState<{ name?: string; price?: string; capacity?: string }>({});
  const priceLocked = locked && !!ticket.ticketId;

  const save = () => {
    const found: typeof errors = {};
    if (!name.trim()) found.name = '이름을 적어 주세요';
    if (paid && !price) found.price = '가격을 적어 주세요. 무료면 0이에요';
    else if (Number(price) > MAX_PRICE) found.price = '1,000만 원까지 정할 수 있어요';
    if (capacity && (Number(capacity) < 1 || Number(capacity) > MAX_CAPACITY)) found.capacity = '1명부터 10만 명까지 정할 수 있어요';
    else if (capacity && Number(capacity) < ticket.applied) found.capacity = `이미 ${ticket.applied}명이 신청했어요`;
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    onSave({ ...ticket, name: name.trim(), price: paid ? Number(price) : 0, capacity: capacity ? Number(capacity) : undefined });
  };

  return (
    <Sheet title="신청 종류" onClose={onClose}>
      <Field label="이름" placeholder="예: 참가, 관람" value={name} onChangeText={setName} error={errors.name} maxLength={30} editable={!seatsOnly} />
      {paid ? (
        <Field label="가격 (원)" value={price} onChangeText={(v) => setPrice(digits(v))} error={errors.price} keyboardType="number-pad" maxLength={8} editable={!priceLocked} hint={priceLocked ? seatsOnly ? '지금은 가격을 바꿀 수 없어요' : '신청한 사람이 있어 가격은 바꿀 수 없어요' : '무료면 0'} />
      ) : null}
      <Field label="정원 (선택)" value={capacity} onChangeText={(v) => setCapacity(digits(v))} error={errors.capacity} keyboardType="number-pad" maxLength={6} hint="비우면 제한이 없어요" />
      <Button label="확인" onPress={save} />
      {onRemove && ticket.applied === 0 ? <Button variant="plain" label="이 종류 빼기" onPress={onRemove} /> : null}
      {ticket.applied > 0 ? <Sub>신청한 사람이 있는 종류는 뺄 수 없어요</Sub> : null}
    </Sheet>
  );
}

/** 질문 하나: 단답 또는 고르기(보기는 한 줄에 하나) */
export function QuestionSheet({ question, limits = EVENT_LIMITS, onSave, onRemove, onClose }: {
  question: QuestionDraft;
  /** 가입 질문은 행사보다 짧다 */
  limits?: QuestionLimits;
  onSave: (question: QuestionDraft) => void;
  onRemove?: () => void;
  onClose: () => void;
}) {
  const [kind, setKind] = useState(question.kind);
  const [label, setLabel] = useState(question.label);
  const [options, setOptions] = useState(question.options.join('\n'));
  const [required, setRequired] = useState(question.required);
  const [errors, setErrors] = useState<{ label?: string; options?: string }>({});

  const save = () => {
    const list = options.split('\n').map((o) => o.trim()).filter(Boolean);
    const found: typeof errors = {};
    if (!label.trim()) found.label = '질문을 적어 주세요';
    if (kind === 'CHOICE') {
      if (list.length < limits.minOptions) found.options = limits.minOptions === 1 ? '보기를 하나 이상 적어 주세요' : `보기를 ${limits.minOptions}개 이상 적어 주세요`;
      else if (list.length > limits.options) found.options = `보기는 ${limits.options}개까지예요`;
      else if (new Set(list).size !== list.length) found.options = '같은 보기가 두 번 있어요';
      else if (list.some((o) => o.length > limits.option)) found.options = `보기 하나는 ${limits.option}자까지예요`;
    }
    setErrors(found);
    if (Object.keys(found).length > 0) return;
    onSave({ ...question, kind, label: label.trim(), options: kind === 'CHOICE' ? list : [], required });
  };

  return (
    <Sheet title="질문" onClose={onClose}>
      <Field label="질문" value={label} onChangeText={setLabel} error={errors.label} maxLength={limits.label} />
      <View style={{ gap: space.sm }}>
        <Label>답하는 방법</Label>
        <View style={{ flexDirection: 'row', gap: space.sm }}>
          <Chip label="직접 적기" on={kind === 'SHORT'} onPress={() => setKind('SHORT')} />
          <Chip label="하나 고르기" on={kind === 'CHOICE'} onPress={() => setKind('CHOICE')} />
        </View>
      </View>
      {kind === 'CHOICE' ? <Field label="보기 (한 줄에 하나)" value={options} onChangeText={setOptions} error={errors.options} multiline /> : null}
      <Check label="꼭 답해야 해요" checked={required} onToggle={() => setRequired(!required)} />
      <Button label="확인" onPress={save} />
      {onRemove ? <Button variant="plain" label="이 질문 빼기" onPress={onRemove} /> : null}
    </Sheet>
  );
}
