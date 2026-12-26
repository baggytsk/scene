import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { AdminScreen, useIsAdmin } from '../../../admin/AdminScreen';
import { useClubNames, useForceClubName } from '../../../admin/api';
import { messageOf } from '../../../api/errors';
import { label } from '../../../reservation/seoul';
import { ListLoading } from '../../../ui/blocks';
import { Button, ErrorState, ErrorText, Field, Note, Row, Section, Title, confirm, notify } from '../../../ui/kit';
import { useFormScroll } from '../../../ui/keyboard';
import { space } from '../../../ui/tokens';

/** 동아리 이름 바로잡기 (서비스 관리자). 오타를 고치거나 사칭한 이름을 되돌린다 */
export default function ForceClubName() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const query = useClubNames(clubId, useIsAdmin());
  const force = useForceClubName(clubId);
  const [name, setName] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string>();
  const scroll = useFormScroll();
  const data = query.data;
  const next = name.trim();

  const submit = async () => {
    if (!data || !(await confirm('동아리 이름을 바꿀까요?', `${data.name} → ${next}\n소유자와 부원에게 알림이 가요.`, '바꾸기', 'primary'))) return;
    setError(undefined);
    try {
      await force.mutateAsync({ name: next, seenName: data.name, reason });
      setName('');
      setReason('');
      notify('이름을 바꿨어요');
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <AdminScreen
      title="동아리 이름 바로잡기"
      footer={data ? <Button label="이름 바꾸기" onPress={submit} busy={force.isPending} disabled={next.length < 2 || next === data.name || !reason.trim()} /> : undefined}
    >
      {query.isPending ? (
        <ListLoading what="동아리를" />
      ) : !data ? (
        <ErrorState message={messageOf(query.error)} onRetry={() => query.refetch()} />
      ) : (
        <ScrollView {...scroll.scrollProps} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <Title>{data.name}</Title>
          <Field label="새 이름" value={name} onChangeText={setName} placeholder="2~30자" maxLength={30} onFocus={scroll.onFocus} />
          <Field label="바꾸는 이유" hint="서비스 관리 기록에만 남고 1년 뒤 지워져요. 동아리에는 보이지 않아요." value={reason} onChangeText={setReason} maxLength={200} multiline onFocus={scroll.onFocus} />
          <ErrorText>{error}</ErrorText>
          <View>
            <Section title="최근 바꾼 기록" />
            {data.changes.map((c, i) => (
              <Row key={i} lines={2} title={`${c.before} → ${c.after}`} sub={[label(c.createdAt), c.byAdmin ? `서비스 관리자 ${c.actorNickname ?? '(탈퇴한 회원)'}` : (c.actorNickname ?? '(탈퇴한 회원)'), c.reason].filter(Boolean).join(', ')} />
            ))}
            {data.changes.length ? null : <Note>이름을 바꾼 적이 없어요.</Note>}
          </View>
        </ScrollView>
      )}
    </AdminScreen>
  );
}
