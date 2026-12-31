import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { RefreshControl, ScrollView, View } from 'react-native';
import { messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useCancelApplication, useClub, useMyApplication } from '../../../club/api';
import { ClubRow } from '../../../club/ClubRow';
import { clubPlace } from '../../../club/codes';
import { monthDay, seoulDate } from '../../../reservation/seoul';
import { Finished, InfoBox } from '../../../ui/blocks';
import { Badge, Button, ErrorState, ErrorText, Header, Loading, Note, Row, Screen, Section, confirm, goBackOr } from '../../../ui/kit';
import { space } from '../../../ui/tokens';
import { PENDING_LABEL } from '../../../ui/words';

/** S-34J · L 내 가입 신청 하나: 기다리는 중이면 취소, 거절됐으면 사유와 다시 신청 */
export default function MyApplication() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const club = useClub(clubId);
  const mine = useMyApplication(clubId, !!me.data);
  const cancel = useCancelApplication(clubId);
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  if (club.isPending || mine.isPending) return <Loading />;

  const back = () => goBackOr('/me/clubs');
  const failed = !club.data ? club : !mine.data ? mine : undefined;
  if (failed) {
    return (
      <Screen>
        <Header title="가입 신청" onBack={back} />
        <ErrorState message={messageOf(failed.error)} onRetry={() => void failed.refetch()} />
      </Screen>
    );
  }
  const c = club.data!;
  const a = mine.data!.application;
  const pending = c.myMembership?.status === 'PENDING';
  const rejected = a?.status === 'REJECTED';
  if (!a || (!pending && !rejected)) {
    const joined = c.myMembership?.status === 'ACTIVE';
    return (
      <Screen>
        <Header title="가입 신청" onBack={back} />
        <Finished
          icon={joined ? 'check' : 'landmark'}
          title={joined ? '이미 가입한 동아리예요' : '가입 신청이 없어요'}
          action={<Button label={joined ? '동아리 홈으로' : '동아리 보기'} onPress={() => (joined ? router.dismissTo(`/club?clubId=${clubId}`) : router.replace(`/clubs/${clubId}`))} />}
        />
      </Screen>
    );
  }
  const ask = async () => {
    if (await confirm('가입 신청을 취소할까요?', `${c.name}에 다시 신청할 수 있어요.`, '취소하기')) {
      cancel.mutate(undefined, { onSuccess: back });
    }
  };
  const when = rejected ? a.rejectedAt && `${monthDay(seoulDate(a.rejectedAt))} 거절` : a.appliedAt && `${monthDay(seoulDate(a.appliedAt))} 신청`;
  const wrote = [
    ...(a.nickname ? [{ label: '동아리 닉네임', value: a.nickname }] : []),
    ...(a.reason ? [{ label: '가입 이유', value: a.reason }] : []),
    ...a.answers.map((x) => ({ label: x.label, value: x.answer })),
  ];
  return (
    <Screen
      wide
      footer={
        rejected ? (
          <>
            {c.recruiting ? <Button label="다시 신청하기" onPress={() => router.push(`/clubs/${clubId}/apply`)} /> : null}
            <Button variant="secondary" label="다른 동아리 찾기" onPress={() => router.push('/clubs')} />
          </>
        ) : (
          <>
            <ErrorText>{cancel.error ? messageOf(cancel.error) : undefined}</ErrorText>
            <Button variant="secondary" label="가입 신청 취소하기" onPress={() => void ask()} busy={cancel.isPending} />
          </>
        )
      }
    >
      <Header title="가입 신청" onBack={back} />
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ gap: space.md, paddingBottom: space.xxl }} refreshControl={<RefreshControl refreshing={false} onRefresh={() => void Promise.all([club.refetch(), mine.refetch()])} />}>
        <ClubRow name={c.name} photo={c.coverPhoto?.thumbUrl} sub={clubPlace(c)} onPress={() => router.push(`/clubs/${clubId}`)} />
        <View>
          <Section title="가입 현황" />
          <Row plain title="가입 신청" sub={when || undefined} right={<Badge label={rejected ? '거절됨' : PENDING_LABEL} />} />
          {rejected ? null : <Note>운영진 확인을 기다리고 있어요. 30일 안에 처리되지 않으면 저절로 취소돼요.</Note>}
        </View>
        {rejected && a.rejectReason ? <InfoBox items={[{ label: '거절 사유', value: a.rejectReason }]} /> : null}
        {rejected && !c.recruiting ? <Note>지금은 새 부원을 받지 않아요.</Note> : null}
        {!rejected && wrote.length ? (
          <View>
            <Section title="신청 내용" />
            <InfoBox items={wrote} />
            <View style={{ paddingTop: space.sm }}>
              <Note>신청 내용은 운영진과 부원 관리 권한자만 봐요.</Note>
            </View>
          </View>
        ) : null}
      </ScrollView>
    </Screen>
  );
}
