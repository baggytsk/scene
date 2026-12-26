import { router, useFocusEffect } from 'expo-router';
import * as SecureStore from 'expo-secure-store';
import { useCallback, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { appleWithdrawalCode } from '../../auth/AppleLogin';
import { useMe } from '../../auth/session';
import { APPLE_USER_KEY, clearTokens, isWeb } from '../../auth/tokens';
import { useWithdraw, useWithdrawalPreview } from '../../auth/withdrawal';
import { queryClient } from '../../queryClient';
import { clearShortcut } from '../../reservation/shortcut';
import { clearRecent } from '../../search/recent';
import { RadioCard } from '../../ui/blocks';
import { Button, ErrorState, ErrorText, Header, InfoRow, Loading, Note, Screen, Section, Sheet, Sub, Title, afterSheet, confirm, notify } from '../../ui/kit';
import { space } from '../../ui/tokens';

/** 회원 탈퇴. 소유자인 동아리가 있으면 먼저 넘기거나 지우게 한다 */
export default function Withdraw() {
  const preview = useWithdrawalPreview();
  const suspended = useMe().data?.status === 'SUSPENDED';
  const withdraw = useWithdraw();
  const [deletePosts, setDeletePosts] = useState(false);
  const [club, setClub] = useState<{ clubId: string; name: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();

  // 소유자를 넘기거나 동아리를 지우고 돌아오면 다시 읽는다
  const { refetch } = preview;
  useFocusEffect(useCallback(() => void refetch(), [refetch]));

  if (!preview.data) {
    return (
      <Screen>
        <Header title="회원 탈퇴" />
        {preview.isError ? <ErrorState message={messageOf(preview.error)} onRetry={() => void refetch()} /> : <Loading />}
      </Screen>
    );
  }
  const { ownedClubs, events, reservations, applications, paidApplications, apple, completesAt } = preview.data;

  const submit = async () => {
    if (!(await confirm('정말 탈퇴할까요?', `지금 모든 기기에서 로그아웃되고, ${day(completesAt)}에 계정이 지워져요. 그 전에 다시 로그인하면 취소돼요.`, '탈퇴하기', 'danger'))) return;
    setError(undefined);
    setBusy(true);
    let appleUser: string | null = null;
    try {
      let code: string | undefined;
      if (apple) {
        code = await appleWithdrawalCode();
        if (code === 'CANCELED') return;
        if (!isWeb) {
          // 연결이 끊기는 순간 '설정에서 끊겼어요' 안내가 따로 뜨지 않게
          appleUser = await SecureStore.getItemAsync(APPLE_USER_KEY);
          await SecureStore.deleteItemAsync(APPLE_USER_KEY);
        }
      }
      const receipt = await withdraw.mutateAsync({ deletePosts, appleAuthorizationCode: code });
      await clearTokens();
      await clearRecent();
      await clearShortcut();
      router.replace('/login');
      queryClient.clear();
      notify(
        '탈퇴를 신청했어요',
        `${day(receipt.completesAt)}에 계정이 지워져요. 그 전에 다시 로그인하면 취소돼요.` +
          (receipt.appleDisconnected === false ? '\n\nApple 연결은 직접 끊어 주세요: iPhone 설정 > 내 이름 > Apple로 로그인 > SCENE.' : ''),
      );
    } catch (e) {
      if (appleUser) {
        await SecureStore.setItemAsync(APPLE_USER_KEY, appleUser);
      }
      setError(messageOf(e));
      void refetch();
    } finally {
      setBusy(false);
    }
  };

  // 정지된 회원은 직접 넘길 수 없어 막지 않는다 (서비스 관리자가 새 소유자를 정한다)
  if (ownedClubs.length && !suspended) {
    return (
      <Screen>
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
      </Screen>
    );
  }

  return (
    <Screen footer={<Button variant="danger" label="탈퇴하기" onPress={submit} busy={busy} />}>
      <Header title="회원 탈퇴" />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          <Title>{`${day(completesAt)}에 계정이 지워져요`}</Title>
          <Sub>그 전에 다시 로그인하면 탈퇴가 취소돼요. 지워진 뒤에는 되돌릴 수 없어요.</Sub>
        </View>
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
              {'다시 로그인해도 돌아오지 않아요.' +
                (paidApplications ? ' 유료 행사의 환불은 주최자에게 직접 요청해 주세요.' : '') +
                (events.some((e) => e.applicants) ? ' 내가 연 행사의 신청자에게는 취소 알림이 가요.' : '')}
            </Note>
          </View>
        ) : null}
        <View style={{ gap: space.sm }}>
          <Section title="내가 쓴 글과 댓글" />
          <RadioCard title="이름 없이 남기기" sub="글은 남고 작성자는 보이지 않아요" on={!deletePosts} onPress={() => setDeletePosts(false)} />
          <RadioCard title="모두 지우기" sub="글, 댓글, 사진, 지난 개인 행사까지 계정과 함께 지워요" on={deletePosts} onPress={() => setDeletePosts(true)} />
        </View>
        {ownedClubs.length ? <Note>{`${ownedClubs.map((c) => c.name).join(', ')}의 소유자는 다른 부원에게 넘어가요. 부원이 나뿐이면 동아리도 지워져요.`}</Note> : null}
        {apple ? <Note>탈퇴하기를 누르면 Apple 확인 창이 떠요. SCENE과 Apple 계정의 연결을 끊는 데 써요.</Note> : null}
        <ErrorText>{error}</ErrorText>
      </ScrollView>
    </Screen>
  );

  function open(path: string) {
    setClub(undefined);
    afterSheet(() => router.push(path as '/me/withdraw'));
  }
}

/** '1월 24일' */
const day = (iso: string) => new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: 'long', day: 'numeric' }).format(new Date(iso));
