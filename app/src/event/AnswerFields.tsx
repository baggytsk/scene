import type { TextInputProps } from 'react-native';
import { View } from 'react-native';
import { ChipGroup, Field, Label } from '../ui/kit';
import { space } from '../ui/tokens';

type Asked = { questionId: string; label: string; kind: 'SHORT' | 'CHOICE'; options: string[]; required: boolean };

/** 신청할 때 답하는 칸들 (행사 신청 · 동아리 가입). 고른 보기를 다시 누르면 빠진다 */
export function AnswerFields({ questions, answers, onAnswer, onFocus }: { questions: readonly Asked[]; answers: Record<string, string>; onAnswer: (questionId: string, value: string) => void; onFocus: TextInputProps['onFocus'] }) {
  return questions.map((q) => {
    const name = q.required ? q.label : `${q.label} (선택)`;
    return q.kind === 'CHOICE' ? (
      <View key={q.questionId} style={{ gap: space.sm }}>
        <Label>{name}</Label>
        <ChipGroup options={q.options.map((o) => ({ value: o, label: o }))} selected={[answers[q.questionId] ?? '']} onPick={(o) => onAnswer(q.questionId, answers[q.questionId] === o ? '' : o)} />
      </View>
    ) : (
      <Field key={q.questionId} onFocus={onFocus} label={name} value={answers[q.questionId] ?? ''} onChangeText={(v) => onAnswer(q.questionId, v)} maxLength={200} />
    );
  });
}

export const missingAnswers = (questions: readonly Asked[], answers: Record<string, string>) => questions.filter((q) => q.required && !answers[q.questionId]?.trim());
/** 적은 답만, 지금 있는 질문의 것만 */
export const answersOf = (questions: readonly Asked[], answers: Record<string, string>) =>
  Object.fromEntries(questions.map((q) => [q.questionId, answers[q.questionId]?.trim()]).filter(([, v]) => v)) as Record<string, string>;
