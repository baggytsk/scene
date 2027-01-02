import { router } from 'expo-router';
import { useState } from 'react';
import { View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useJoinQuestions, useSaveJoinQuestions, type JoinQuestion } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { QuestionSheet, type QuestionDraft } from '../../../../event/TicketSheet';
import { ListLoading, MenuRow } from '../../../../ui/blocks';
import { Button, ErrorState, ErrorText, Note, Row } from '../../../../ui/kit';
import { DragList, DragScroll } from '../../../../ui/DragList';
import { useConfirmLeave } from '../../../../ui/leave';
import { space } from '../../../../ui/tokens';

const MAX = 5;
const LIMITS = { label: 60, minOptions: 2, options: 10, option: 30 };
let keys = 0;

/** 가입 질문 정하기. 통째로 저장한다 */
export default function JoinQuestions() {
  const { clubId, club, perms } = useManaged();
  const query = useJoinQuestions(clubId, perms.has('MEMBER_MANAGE'));
  if (!query.data || !club.data) {
    return (
      <ManageScreen form title="가입 질문" club={club} need="MEMBER_MANAGE">
        {query.isPending ? <ListLoading what="질문을" /> : <ErrorState message={messageOf(query.error)} onRetry={() => void query.refetch()} />}
      </ManageScreen>
    );
  }
  return <Editor clubId={clubId} club={club} saved={query.data.items ?? []} auto={club.data.joinPolicy === 'AUTO'} />;
}

function Editor({ clubId, club, saved, auto }: { clubId: string; club: ReturnType<typeof useManaged>['club']; saved: JoinQuestion[]; auto: boolean }) {
  const [questions, setQuestions] = useState<QuestionDraft[]>(() => saved.map((q) => ({ key: q.questionId, ...q })));
  const [editing, setEditing] = useState<QuestionDraft | null>(null);
  const [dirty, setDirty] = useState(false);
  const [error, setError] = useState<string>();
  const save = useSaveJoinQuestions(clubId);
  const leave = useConfirmLeave(dirty);
  const change = (next: QuestionDraft[]) => {
    setQuestions(next);
    setDirty(true);
    setEditing(null);
  };
  const exists = questions.some((q) => q.key === editing?.key);

  const submit = async () => {
    setError(undefined);
    try {
      await save.mutateAsync(questions.map(({ questionId, label, kind, options, required }) => ({ questionId, label, kind, options, required })));
      leave(() => router.back());
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <ManageScreen form title="가입 질문" club={club} need="MEMBER_MANAGE" footer={<Button label="저장하기" onPress={submit} busy={save.isPending} disabled={!dirty} />}>
      <DragScroll contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }}>
        {auto ? <Note>가입 방식이 바로 가입이라 지금은 질문을 묻지 않아요.</Note> : null}
        <View>
          <Row plain title="가입 이유" sub="기본, 선택, 직접 적기" />
          <DragList
            items={questions}
            keyOf={(q) => q.key}
            nameOf={(q) => q.label}
            onReorder={change}
            render={(q) => <Row plain right={null} title={q.label} lines={2} sub={[q.required ? '필수' : '선택', q.kind === 'CHOICE' ? `보기 ${q.options.length}개` : '직접 적기'].join(', ')} onPress={() => setEditing(q)} />}
          />
          {questions.length < MAX ? <MenuRow last icon="plus" title="질문 추가하기" onPress={() => setEditing({ key: `new${keys++}`, kind: 'SHORT', label: '', options: [], required: false })} /> : null}
        </View>
        {questions.length < MAX ? null : <Note>{`질문은 ${MAX}개까지 넣을 수 있어요.`}</Note>}
        <View style={{ gap: space.sm }}>
          <Note>연락처, 주민등록번호, 건강 정보는 묻지 마세요.</Note>
          <Note>답변은 승인하거나 거절하면 지워져요.</Note>
        </View>
        <ErrorText>{error}</ErrorText>
      </DragScroll>
      {editing ? (
        <QuestionSheet
          question={editing}
          limits={LIMITS}
          onClose={() => setEditing(null)}
          onSave={(q) => change(exists ? questions.map((x) => (x.key === q.key ? q : x)) : [...questions, q])}
          onRemove={exists ? () => change(questions.filter((q) => q.key !== editing.key)) : undefined}
        />
      ) : null}
    </ManageScreen>
  );
}
