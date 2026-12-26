import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useCancelApplication, useMyClubs, type MyClub } from '../../club/api';
import { clubPlace } from '../../club/codes';
import { roleOf } from '../../club/members';
import { monthDay, seoulDate } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { Badge, Button, Empty, ErrorState, ErrorText, Header, Loading, Note, Row, Screen, Section, Sheet } from '../../ui/kit';
import { space } from '../../ui/tokens';

/** S-68 가입 신청 현황: 기다리는 신청(취소할 수 있음)과 승인된 동아리 */
export default function MyClubApplications() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return <Applications />;
}

function Applications() {
  const mine = useMyClubs(true);
  const pending = mine.data?.items?.filter((c) => c.status === 'PENDING') ?? [];
  const active = mine.data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  return (
    <Screen>
      <Header title="가입 신청 현황" />
      {mine.isPending ? (
        <ListLoading what="신청을" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : pending.length + active.length === 0 ? (
        <Empty title="가입 신청이 없어요" action={<Button label="동아리 찾기" onPress={() => router.push('/clubs')} />}>
          동아리를 찾아 신청해 보세요.
        </Empty>
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.md }}>
          {pending.length ? (
            <View>
              {pending.map((c) => (
                <Pending key={c.clubId} club={c} />
              ))}
            </View>
          ) : null}
          {active.length ? (
            <View>
              <Section title="지난 신청" />
              {active.map((c) => (
                <Row key={c.clubId} title={c.name} sub={`${clubPlace(c)}, ${roleOf(c)}`} right={<Badge label="승인됨" tone="strong" />} onPress={() => router.navigate(`/club?clubId=${c.clubId}`)} />
              ))}
            </View>
          ) : null}
          <Note>승인 결과는 알림으로 알려드려요.</Note>
        </ScrollView>
      )}
    </Screen>
  );
}

function Pending({ club }: { club: MyClub }) {
  const cancel = useCancelApplication(club.clubId);
  const [asking, setAsking] = useState(false);
  return (
    <View>
      <Row
        title={club.name}
        sub={[club.appliedAt && `${monthDay(seoulDate(club.appliedAt))} 신청`, '운영진 확인 중'].filter(Boolean).join(', ')}
        right={<Badge label="승인 대기" />}
        onPress={() => router.push(`/clubs/${club.clubId}`)}
      />
      <Button variant="plain" label="신청 취소하기" onPress={() => setAsking(true)} busy={cancel.isPending} />
      <ErrorText>{cancel.error ? messageOf(cancel.error) : undefined}</ErrorText>
      {asking ? (
        <Sheet title="가입 신청을 취소할까요?" message={`${club.name}에 다시 신청할 수 있어요.`} onClose={() => setAsking(false)}>
          <Button
            variant="danger"
            label="신청 취소하기"
            onPress={() => {
              setAsking(false);
              cancel.mutate();
            }}
          />
          <Button variant="plain" label="계속 기다리기" onPress={() => setAsking(false)} />
        </Sheet>
      ) : null}
    </View>
  );
}
