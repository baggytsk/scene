import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useJoinQuestions, useSaveJoinQuestions, type JoinQuestion } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { QuestionSheet, type QuestionDraft } from '../../../../event/TicketSheet';
import { ListLoading, MenuRow } from '../../../../ui/blocks';
import { Button, ErrorState, ErrorText, IconButton, Note, Row, useStacked } from '../../../../ui/kit';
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
  const stacked = useStacked();
  /** 신청 화면에서 묻는 순서 */
  const move = (at: number, to: number) => {
    const next = [...questions];
    [next[at], next[to]] = [next[to], next[at]];
    change(next);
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
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }}>
        <Note>답변은 운영진과 부원 관리 권한자만 볼 수 있어요.</Note>
        {auto ? <Note>지금은 바로 가입이라 묻지 않아요. 가입 방식을 승인 필요로 바꾸면 이 질문을 물어요.</Note> : null}
        <View>
          <Row plain title="가입 이유" sub="기본, 선택, 직접 적기" />
          {/* 버튼 안에 버튼을 넣지 않는다: 화면 읽기로 화살표를 누를 수 없다 */}
          {questions.map((q, i) => (
            <View key={q.key} style={stacked ? undefined : { flexDirection: 'row', alignItems: 'center' }}>
              <View style={stacked ? undefined : { flex: 1 }}>
                <Row plain right={null} title={q.label} lines={stacked ? 0 : 2} sub={[q.required ? '필수' : '선택', q.kind === 'CHOICE' ? `보기 ${q.options.length}개` : '직접 적기'].join(', ')} onPress={() => setEditing(q)} />
              </View>
              <View style={{ flexDirection: 'row', justifyContent: stacked ? 'flex-start' : 'flex-end', minWidth: 88 }}>
                {i > 0 ? <IconButton icon="up" name={`${q.label} 위로 옮기기`} onPress={() => move(i, i - 1)} /> : null}
                {i < questions.length - 1 ? <IconButton icon="down" name={`${q.label} 아래로 옮기기`} onPress={() => move(i, i + 1)} /> : null}
              </View>
            </View>
          ))}
          {questions.length < MAX ? <MenuRow last icon="plus" title="질문 추가하기" onPress={() => setEditing({ key: `new${keys++}`, kind: 'SHORT', label: '', options: [], required: false })} /> : null}
        </View>
        {questions.length < MAX ? null : <Note>{`질문은 ${MAX}개까지 넣을 수 있어요.`}</Note>}
        <View style={{ gap: space.sm }}>
          <Note>주민등록번호, 건강, 연락처처럼 민감한 정보는 묻지 마세요.</Note>
          <Note>답은 승인하거나 거절하면 바로 지워져요. 나중에도 필요한 내용은 가입한 뒤에 물어보세요.</Note>
        </View>
        <ErrorText>{error}</ErrorText>
      </ScrollView>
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
