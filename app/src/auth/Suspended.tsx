import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../api/errors';
import { CONTACT_EMAIL, contactUs } from '../contact';
import { REASONS, suspendedUntil } from '../report/labels';
import { Button, ErrorText, InfoRow, Note, Screen, Sub, Title, TopBar } from '../ui/kit';
import { space } from '../ui/tokens';
import type { Me } from './session';
import { signOut } from './signOut';

/** 이용이 정지된 회원에게 탭 대신 보이는 화면. 문의 · 로그아웃 · 탈퇴만 할 수 있다 */
export function Suspended({ suspension }: { suspension: Me['suspension'] }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string>();
  const leave = async () => {
    setBusy(true);
    setError(undefined);
    try {
      await signOut();
    } catch (e) {
      setError(messageOf(e));
    } finally {
      setBusy(false);
    }
  };
  return (
    <Screen
      footer={
        <>
          <ErrorText>{error}</ErrorText>
          <Button label="문의하기" onPress={() => contactUs('이용 정지 문의')} />
          <Button variant="secondary" label="로그아웃" busy={busy} onPress={leave} />
          <Button variant="plain" label="회원 탈퇴" onPress={() => router.push('/me/withdraw')} />
        </>
      }
    >
      <TopBar title="이용 정지" />
      <ScrollView contentContainerStyle={{ gap: space.lg }}>
        <View style={{ gap: space.sm }}>
          <Title>이용이 정지된 계정이에요</Title>
          <Sub>신고를 확인한 결과 이용약관을 어긴 것으로 판단했어요.</Sub>
        </View>
        {/* 사유를 주지 않는 앞 버전 서버에서도 줄은 남긴다 */}
        <View>
          <InfoRow label="사유" value={suspension ? REASONS[suspension.reason] : '확인할 수 없어요'} />
          <InfoRow label="기간" value={suspension ? suspendedUntil(suspension.endsAt) : '확인할 수 없어요'} />
        </View>
        <Note>정지된 동안에는 문의하기, 서비스 공지 보기, 로그아웃, 회원 탈퇴만 할 수 있어요. 동아리와 행사 화면은 열리지 않아요.</Note>
        <InfoRow label="서비스 공지" onPress={() => router.push('/notifications?tab=notice')} />
        <Note>{`${suspension?.endsAt ? '기간이 끝나면 저절로 풀려요. ' : ''}이의가 있으면 ${CONTACT_EMAIL}으로 알려 주세요.`}</Note>
      </ScrollView>
    </Screen>
  );
}
