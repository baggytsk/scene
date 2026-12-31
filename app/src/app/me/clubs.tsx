import { Redirect, router } from 'expo-router';
import { RefreshControl, ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useMyClubs } from '../../club/api';
import { ClubRow } from '../../club/ClubRow';
import { clubPlace } from '../../club/codes';
import { useRejectedApplications } from '../../club/rejected';
import { monthDay, seoulDate } from '../../reservation/seoul';
import { Finished, ListLoading, RetryLine } from '../../ui/blocks';
import { Button, ErrorState, Header, Loading, Note, Screen, Section } from '../../ui/kit';
import { space } from '../../ui/tokens';
import { ProfileShell, useWebWide } from '../../me/ProfileShell';
import { PENDING_LABEL } from '../../ui/words';

/** S-68 가입 신청 현황: 기다리는 신청과 거절된 신청. 누르면 하나씩 본다 */
export default function MyClubApplications() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return <Applications />;
}

function Applications() {
  const mine = useMyClubs(true);
  const turned = useRejectedApplications(true);
  const pending = mine.data?.items?.filter((c) => c.status === 'PENDING') ?? [];
  const rejected = turned.data?.items ?? [];
  const wide = useWebWide();
  return (
    <ProfileShell><Screen wide={isWeb}>
      <Header title="가입 신청 현황" />
      {mine.isPending || turned.isPending ? (
        <ListLoading what="신청을" left="round" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : (
        <ScrollView style={{ flex: 1 }} contentContainerStyle={{ flexGrow: 1, gap: space.md, paddingBottom: space.xxl }} refreshControl={<RefreshControl refreshing={false} onRefresh={() => void Promise.all([mine.refetch(), turned.refetch()])} />}>
          <View style={wide ? { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'flex-start', gap: space.xl } : { gap: space.md }}>
          {pending.length ? (
            <View style={wide ? { flexBasis: 300, flexGrow: 1 } : undefined}>
              <Section title="신청 중" />
              {pending.map((c) => (
                <ClubRow key={c.clubId} name={c.name} photo={c.coverThumbUrl} sub={[clubPlace(c), c.appliedAt && `${monthDay(seoulDate(c.appliedAt))} 신청`].filter(Boolean).join(', ')} badge={PENDING_LABEL} onPress={() => router.push(`/clubs/${c.clubId}/application`)} />
              ))}
              <Note>승인 결과는 알림으로 알려드려요.</Note>
            </View>
          ) : null}
          {rejected.length ? (
            <View style={wide ? { flexBasis: 300, flexGrow: 1 } : undefined}>
              <Section title="거절됨" />
              {rejected.map((c) => (
                <ClubRow key={c.clubId} name={c.name} photo={c.coverThumbUrl} sub={`${clubPlace(c)}, ${monthDay(seoulDate(c.rejectedAt))} 거절`} badge="거절됨" onPress={() => router.push(`/clubs/${c.clubId}/application`)} />
              ))}
              <Note>거절된 신청은 90일 동안 보여요.</Note>
            </View>
          ) : null}
          </View>
          {turned.isError && !turned.data ? <RetryLine what="거절된 신청을" onRetry={() => void turned.refetch()} /> : null}
          {pending.length + rejected.length === 0 && turned.data ? (
            <Finished icon="landmark" title="가입 신청이 없어요" action={<Button label="동아리 찾기" onPress={() => router.push('/clubs')} />}>
              동아리를 찾아 신청해 보세요.
            </Finished>
          ) : null}
        </ScrollView>
      )}
    </Screen></ProfileShell>
  );
}
