import { router } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { CONTACT_EMAIL, contactUs } from '../contact';
import { REASONS, suspendedUntil } from '../report/labels';
import { Button, InfoRow, Note, Screen, Sub, Title, TopBar } from '../ui/kit';
import { space } from '../ui/tokens';
import type { Me } from './session';
import { signOut } from './signOut';

/** 이용이 정지된 회원에게 탭 대신 보이는 화면. 문의 · 로그아웃 · 탈퇴만 할 수 있다 */
export function Suspended({ suspension }: { suspension: Me['suspension'] }) {
  const [busy, setBusy] = useState(false);
  return (
    <Screen
      footer={
        <>
          <Button label="문의하기" onPress={() => contactUs('이용 정지 문의')} />
          <Button
            variant="secondary"
            label="로그아웃"
            busy={busy}
            onPress={() => {
              setBusy(true);
              void signOut();
            }}
          />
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
        {suspension ? (
          <View>
            <InfoRow label="사유" value={REASONS[suspension.reason]} />
            <InfoRow label="기간" value={suspendedUntil(suspension.endsAt)} />
          </View>
        ) : null}
        <InfoRow label="서비스 공지" onPress={() => router.push('/notifications?tab=notice')} />
        <Note>{`${suspension?.endsAt ? '기간이 끝나면 저절로 풀려요. ' : ''}이의가 있으면 ${CONTACT_EMAIL}으로 알려 주세요.`}</Note>
      </ScrollView>
    </Screen>
  );
}
