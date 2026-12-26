import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { Button, ChipGroup, Field, Header, Screen, Sub, Title } from './kit';
import { useFormScroll } from './keyboard';
import { useConfirmLeave } from './leave';
import { space } from './tokens';

export const OTHER = '기타';

/** 거절 · 반려 사유 고르기 (S-43C · S-62). 다른 화면이 자기 대신 그린다. 뒤로 가면 그 화면으로 */
export function ReasonScreen({ heading, title, sub, reasons, placeholder, hint, optional, maxLength, submitLabel, busy, onBack, onSubmit }: {
  heading: string;
  title: string;
  sub?: string;
  /** '기타'는 뒤에 붙는다 */
  reasons: readonly string[];
  placeholder: string;
  /** 입력 칸 아래 */
  hint?: string;
  /** 사유 없이도 보낼 수 있다 */
  optional?: boolean;
  maxLength: number;
  submitLabel: string;
  busy: boolean;
  onBack: () => void;
  /** 화면을 옮기려면 leave로 감싼다 (뒤로 막기를 먼저 푼다) */
  onSubmit: (reason: string, leave: (go: () => void) => void) => void;
}) {
  const [picked, setPicked] = useState<string>();
  const [text, setText] = useState('');
  const scroll = useFormScroll();
  const leave = useConfirmLeave(false, onBack);
  // 고른 사유 뒤에 ': '로 이어 보낸다. 다 적은 뒤에 사유를 고르면 넘칠 수 있다
  const room = maxLength - (picked && picked !== OTHER ? picked.length + 2 : 0);
  const over = text.trim().length > room;
  const reason = [picked === OTHER ? '' : picked, text.trim()].filter(Boolean).join(': ');
  return (
    <Screen footer={<Button variant="secondary" label={submitLabel} onPress={() => onSubmit(reason, leave)} disabled={over || (!reason && !optional)} busy={busy} />}>
      <Header title={heading} onBack={onBack} />
      <ScrollView {...scroll.scrollProps} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xl }}>
        <View style={{ gap: space.sm }}>
          <Title>{title}</Title>
          {sub ? <Sub>{sub}</Sub> : null}
        </View>
        <ChipGroup options={[...reasons, OTHER].map((r) => ({ value: r, label: r }))} selected={picked ? [picked] : []} onPick={(r) => setPicked(picked === r ? undefined : r)} />
        <Field label={picked && picked !== OTHER ? '덧붙일 말 (선택)' : optional ? '직접 입력 (선택)' : '직접 입력'} hint={hint} placeholder={placeholder} value={text} onChangeText={setText} maxLength={room} error={over ? `${room}자까지 적을 수 있어요` : undefined} multiline onFocus={scroll.onFocus} />
      </ScrollView>
    </Screen>
  );
}
