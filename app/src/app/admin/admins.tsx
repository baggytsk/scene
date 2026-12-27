import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { AdminScreen, useIsAdmin } from '../../admin/AdminScreen';
import { useAdminActions, useAdminCandidate, useServiceAdmins, type ServiceAdminItem } from '../../admin/api';
import { ApiError, messageOf } from '../../api/errors';
import { useMe, useRefreshMe } from '../../auth/session';
import { monthDay, seoulDate } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { Avatar, Button, Empty, ErrorState, ErrorText, Note, Row, SearchField, Section, confirm } from '../../ui/kit';
import { space } from '../../ui/tokens';

const day = (iso: string) => `${seoulDate(iso).slice(0, 4)}년 ${monthDay(seoulDate(iso))}`;

/** 서비스 관리자 목록 · 추가 · 빼기 (FN-51) */
export default function Admins() {
  const me = useMe();
  const refreshMe = useRefreshMe();
  const admins = useServiceAdmins(useIsAdmin());
  const { grant, revoke } = useAdminActions();
  const [text, setText] = useState('');
  // 정확히 같은 닉네임만 찾으므로 치는 동안이 아니라 찾기를 누를 때
  const [asked, setAsked] = useState('');
  const found = useAdminCandidate(asked);
  const [error, setError] = useState<string>();
  // 찾은 뒤 닉네임을 고치면 앞에 찾은 사람은 치운다
  const current = asked !== '' && asked === text.trim();
  const person = current ? found.data : undefined;
  const nobody = current && found.error instanceof ApiError && found.error.problem.status === 404;
  const already = admins.data?.items.some((a) => a.userId === person?.userId);

  const run = async (work: () => Promise<unknown>) => {
    setError(undefined);
    try {
      await work();
      return true;
    } catch (e) {
      setError(messageOf(e));
      return false;
    }
  };
  const add = async () => {
    const user = person;
    if (!user) return;
    if (!(await confirm('관리자로 추가할까요?', `${user.nickname}님이 행사 검수, 신고 처리, 공지, 관리자 추가까지 모두 할 수 있게 돼요.`, '추가하기', 'primary'))) return;
    if (await run(() => grant.mutateAsync(user.userId))) {
      setText('');
      setAsked('');
    }
  };
  const remove = async (a: ServiceAdminItem) => {
    const mine = a.userId === me.data?.publicId;
    if (!(await confirm(mine ? '나를 관리자에서 뺄까요?' : '관리자에서 뺄까요?', mine ? '바로 관리 화면을 볼 수 없게 돼요. 다시 하려면 다른 관리자가 추가해야 해요.' : `${a.nickname}님은 바로 관리 화면을 볼 수 없게 돼요.`, '빼기', 'primary'))) return;
    if ((await run(() => revoke.mutateAsync(a.userId))) && mine) {
      router.navigate('/my');
      void refreshMe();
    }
  };

  return (
    <AdminScreen title="서비스 관리자">
      <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          <Section title="관리자 추가" />
          <SearchField value={text} onChangeText={setText} onSubmitEditing={() => setAsked(text.trim())} placeholder="닉네임 전체" accessibilityLabel="추가할 사람의 닉네임" autoCapitalize="none" autoCorrect={false} maxLength={50} />
          {person ? (
            <Row
              left={<Avatar uri={person.photoUrl} name={person.nickname} />}
              title={person.nickname}
              sub={[`${day(person.joinedAt)} 가입`, ...person.clubs].join(', ')}
              right={already ? undefined : <Button small label="추가" onPress={add} busy={grant.isPending} />}
            />
          ) : (
            <Button variant="secondary" label="찾기" onPress={() => setAsked(text.trim())} disabled={!text.trim()} busy={found.isFetching} />
          )}
          {person && already ? <Note>이미 관리자예요.</Note> : null}
          {nobody ? <Note>{`닉네임이 '${asked}'인 회원이 없어요. 닉네임 전체를 정확히 적어 주세요.`}</Note> : <ErrorText>{current && found.isError ? messageOf(found.error) : undefined}</ErrorText>}
        </View>
        <ErrorText>{error}</ErrorText>
        <View>
          <Section title="지금 관리자" />
          {admins.isPending ? (
            <ListLoading what="관리자를" />
          ) : !admins.data ? (
            <ErrorState message={messageOf(admins.error)} onRetry={() => admins.refetch()} />
          ) : (
            admins.data.items.map((a) => (
              <Row
                key={a.userId}
                title={a.userId === me.data?.publicId ? `${a.nickname} (나)` : a.nickname}
                sub={[a.grantedBy ? `${a.grantedBy}님이 추가` : '', day(a.grantedAt)].filter(Boolean).join(', ')}
                right={admins.data.items.length > 1 ? <Button small variant="secondary" label="빼기" onPress={() => remove(a)} busy={revoke.isPending && revoke.variables === a.userId} /> : undefined}
              />
            ))
          )}
          {admins.data && !admins.data.items.length ? <Empty title="관리자가 없어요" /> : null}
        </View>
      </ScrollView>
    </AdminScreen>
  );
}
