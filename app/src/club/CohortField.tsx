import type { TextInputProps } from 'react-native';
import { Field } from '../ui/kit';

/** 기수 칸 (1~999, 비우면 없음) */
export function CohortField({ value, onChange, onFocus, hint }: { value: string; onChange: (value: string) => void; onFocus?: TextInputProps['onFocus']; hint?: string }) {
  return <Field label="기수 (선택)" value={value} onChangeText={(v) => onChange(v.replace(/\D/g, '').replace(/^0+/, ''))} placeholder="예: 23" keyboardType="number-pad" maxLength={3} hint={hint} onFocus={onFocus} />;
}
