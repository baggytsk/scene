import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import * as SecureStore from 'expo-secure-store';
import { useCallback, useEffect, useState } from 'react';
import { Platform, ScrollView, View } from 'react-native';
import { ApiError, ShownError, messageOf } from '../../api/errors';
import { appleWithdrawalCode } from '../../auth/AppleLogin';
import { PROOF_FAILED, startBrowserWithdrawal, webDeletePosts, withdrawWithCode } from '../../auth/browserWithdrawal';
import { useMe } from '../../auth/session';
import { APPLE_USER_KEY, isWeb } from '../../auth/tokens';
import { useWithdrawalPreview, withdraw, withdrawalDay } from '../../auth/withdrawal';
import { InfoBox, RadioCard } from '../../ui/blocks';
import { Button, Check, ErrorState, ErrorText, Header, InfoRow, Loading, Note, Screen, Section, Sheet, Sub, Title, afterSheet, confirm } from '../../ui/kit';
import { space } from '../../ui/tokens';
import { ProfileShell, useWebWide } from '../../me/ProfileShell';

/** 회원 탈퇴. 소유자인 동아리가 있으면 먼저 넘기거나 지우게 한다. 본인 확인이 끝나야 신청된다 */
export default function Withdraw() {
  // 앱: 카카오나 구글을 거친 딥링크의 code. 웹: 본인 확인을 마치고 돌아오면 confirmed=1 (서버가 구운 5분 쿠키가 증거)
  const params = useLocalSearchParams<{ code?: string; error?: string; confirmed?: string }>();
  const preview = useWithdrawalPreview();
  const suspended = useMe().data?.status === 'SUSPENDED';
  const [deletePosts, setDeletePosts] = useState(webDeletePosts);
  const [confirmed, setConfirmed] = useState(isWeb && params.confirmed === '1');
  const [agreed, setAgreed] = useState(isWeb && params.confirmed === '1');
  const [club, setClub] = useState<{ clubId: string; name: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | undefined>(params.error ? PROOF_FAILED : undefined);
  const wide = useWebWide();

  // 소유자를 넘기거나 동아리를 지우고 돌아오면 다시 읽는다
  const { refetch } = preview;
  useFocusEffect(useCallback(() => void refetch(), [refetch]));

  const run = useCallback(
    async (task: () => Promise<void>) => {
      setError(undefined);
      setBusy(true);
      try {
        await task();
      } catch (e) {
        const again = e instanceof ApiError && e.code === 'REAUTH_REQUIRED';
        if (again) setConfirmed(false);
        setError(again ? '본인 확인이 끝나지 않았어요. 다시 해 주세요.' : messageOf(e));
        void refetch();
      } finally {
        setBusy(false);
      }
    },
    [refetch],
  );
  const { code } = params;
  useEffect(() => {
    if (!isWeb && code) {
      void run(() => withdrawWithCode(code));
    }
  }, [code, run]);

  // 화면이 떠 있는 채로 딥링크가 다시 오면 그 결과도 반영한다
  const { error: linkError, confirmed: linkConfirmed } = params;
  useEffect(() => {
    if (linkError) setError(PROOF_FAILED);
  }, [linkError]);
  useEffect(() => {
    if (isWeb && linkConfirmed === '1') {
      setConfirmed(true);
      setAgreed(true);
    }
  }, [linkConfirmed]);

  // 웹 본인 확인 쿠키는 5분짜리다. 지나면 화면도 확인 전으로 돌린다
  useEffect(() => {
    if (!isWeb || !confirmed) return;
    const timer = setTimeout(() => {
      setConfirmed(false);
      setError('본인 확인이 만료됐어요. 다시 해 주세요.');
    }, 5 * 60 * 1000);
    return () => clearTimeout(timer);
  }, [confirmed]);

  if (!preview.data) {
    return (
      <ProfileShell><Screen wide={isWeb}>
        <Header title="회원 탈퇴" />
        {preview.isError ? <ErrorState message={messageOf(preview.error)} onRetry={() => void refetch()} /> : <Loading />}
      </Screen></ProfileShell>
    );
  }
  const { ownedClubs, events, reservations, applications, paidApplications, apple, google, completesAt } = preview.data;
  // Apple 본인 확인은 iOS 앱에서만 받는다. 웹과 Android에서는 Apple로 가입했어도 카카오로 확인한다
  const appleHere = apple && Platform.OS === 'ios';
  const provider = google ? 'google' : 'kakao';
  const providerName = google ? 'Google' : '카카오';

  const submit = async () => {
    if (isWeb && !confirmed) {
      return run(() => startBrowserWithdrawal(provider, deletePosts));
    }
    if (!(await confirm('정말 탈퇴할까요?', `지금 모든 기기에서 로그아웃되고, ${withdrawalDay(completesAt)}에 계정이 지워져요. 그 전에 다시 로그인하면 취소할 수 있어요.`, '탈퇴하기', 'danger'))) return;
    await run(() => (isWeb ? withdraw({ deletePosts }) : appleHere ? withApple() : startBrowserWithdrawal(provider, deletePosts)));
  };

  const withApple = async () => {
    const appleAuthorizationCode = await appleWithdrawalCode();
    if (appleAuthorizationCode === 'CANCELED') return;
    if (!appleAuthorizationCode) throw new ShownError(PROOF_FAILED);
    // 연결이 끊기는 순간 '설정에서 끊겼어요' 안내가 따로 뜨지 않게 지워 두고, 신청하지 못했으면 되돌린다
    const appleUser = await SecureStore.getItemAsync(APPLE_USER_KEY);
    await SecureStore.deleteItemAsync(APPLE_USER_KEY);
    try {
      await withdraw({ deletePosts, appleAuthorizationCode });
    } catch (e) {
      if (appleUser) await SecureStore.setItemAsync(APPLE_USER_KEY, appleUser);
      throw e;
    }
  };

  // 정지된 회원은 직접 넘길 수 없어 막지 않는다 (서비스 관리자가 새 소유자를 정한다)
  if (ownedClubs.length && !suspended) {
    return (
      <ProfileShell><Screen wide={isWeb}>
        <Header title="회원 탈퇴" />
        <ScrollView contentContainerStyle={{ gap: space.lg }}>
          <View style={{ gap: space.sm }}>
            <Title>먼저 동아리를 넘겨 주세요</Title>
            <Sub>소유자인 동아리가 있으면 탈퇴할 수 없어요. 다른 부원에게 넘기거나 동아리를 삭제해 주세요.</Sub>
          </View>
          <View>
            {ownedClubs.map((c) => (
              <InfoRow key={c.clubId} label={c.name} onPress={() => setClub(c)} />
            ))}
          </View>
        </ScrollView>
        {club ? (
          <Sheet title={club.name} onClose={() => setClub(undefined)}>
            <Button label="소유자 이전하기" onPress={() => open(`/clubs/${club.clubId}/manage/transfer`)} />
            <Button variant="plain" label="동아리 삭제하기" onPress={() => open(`/clubs/${club.clubId}/manage/delete`)} />
          </Sheet>
        ) : null}
      </Screen></ProfileShell>
    );
  }

  return (
    <ProfileShell><Screen wide={isWeb} footer={<Button variant={isWeb && !confirmed ? 'primary' : 'danger'} label={isWeb && !confirmed ? `${providerName}로 본인 확인하기` : '탈퇴하기'} onPress={submit} busy={busy} disabled={!agreed} />}>
      <Header title="회원 탈퇴" />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={wide ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : { gap: space.lg }}>
          <View style={wide ? { flex: 1.1, gap: space.lg } : { gap: space.lg }}>
        <View style={{ gap: space.sm }}>
          <Title>{`${withdrawalDay(completesAt)}에 계정이 지워져요`}</Title>
          <Sub>그 전에 다시 로그인하면 취소할 수 있어요. 지워진 뒤에는 되돌릴 수 없어요.</Sub>
        </View>
        <InfoBox
          items={[
            { label: '지워지는 정보', value: `닉네임, 실명, 소개, 사진, 내 포지션, 스크랩과 신청했어요로 표시한 행사${deletePosts ? ', 글과 댓글' : ''}` },
            { label: '남는 정보', value: deletePosts ? '누구인지 알 수 없는 예약 시간' : '작성자 이름이 없는 글과 댓글, 누구인지 알 수 없는 예약 시간' },
          ]}
        />
        {reservations || applications || events.length ? (
          <View style={{ gap: space.sm }}>
            <View>
              <Section title="지금 바로 취소돼요" />
              {reservations ? <InfoRow label="연습실 예약" value={`${reservations}건`} /> : null}
              {applications ? <InfoRow label="행사 신청" value={`${applications}건`} /> : null}
              {events.map((e) => (
                <InfoRow key={e.eventId} label={e.title} value={`신청자 ${e.applicants}명`} />
              ))}
            </View>
            <Note>
              {'탈퇴를 취소해도 돌아오지 않아요.' +
                (paidApplications ? ' 유료 행사의 환불은 주최자에게 직접 요청해 주세요.' : '') +
                (events.some((e) => e.applicants) ? ' 내가 연 행사의 신청자에게는 취소 알림이 가요.' : '')}
            </Note>
          </View>
        ) : null}
          </View>
          <View style={wide ? { flex: 1, gap: space.lg } : { gap: space.lg }}>
        <View style={{ gap: space.sm }}>
          <Section title="내가 쓴 글과 댓글" />
          <RadioCard title="이름 없이 남기기" sub="글은 남고 작성자는 보이지 않아요" on={!deletePosts} onPress={() => setDeletePosts(false)} />
          <RadioCard title="모두 지우기" sub="글, 댓글, 사진, 지난 개인 행사까지 계정과 함께 지워요" on={deletePosts} onPress={() => setDeletePosts(true)} />
        </View>
        {ownedClubs.length ? <Note>{`${ownedClubs.map((c) => c.name).join(', ')}의 소유자는 다른 부원에게 넘어가요. 부원이 나뿐이면 동아리도 지워져요.`}</Note> : null}
        <Check label="지워지는 것과 취소되는 것을 확인했어요" checked={agreed} onToggle={() => setAgreed(!agreed)} />
        <Note>
          {confirmed
            ? '본인 확인을 마쳤어요. 5분 안에 탈퇴하기를 눌러 주세요.'
            : appleHere
              ? '탈퇴하기를 누르면 Apple 확인 창이 떠요. 본인인지 확인하고 SCENE과 Apple 계정의 연결을 끊는 데 써요.'
              : apple
                ? '본인인지 확인하려고 카카오에서 한 번 더 로그인해요. Apple 계정 연결은 탈퇴한 뒤 직접 끊어 주세요.'
                : `본인인지 확인하려고 ${providerName}에서 한 번 더 로그인해요.`}
        </Note>
        <ErrorText>{error}</ErrorText>
          </View>
        </View>
      </ScrollView>
    </Screen></ProfileShell>
  );

  function open(path: string) {
    setClub(undefined);
    afterSheet(() => router.push(path as '/me/withdraw'));
  }
}
