import { router } from 'expo-router';
import { View } from 'react-native';
import { Button, Header, HeaderNote, Row, Screen, Sub, Title } from '../../ui/kit';
import { useConfirmLeave } from '../../ui/leave';
import { space } from '../../ui/tokens';

/** S-05 동아리 연결 (가입 3/3, 가입 직후 한 번) */
export default function ConnectClub() {
  // 가입은 이미 끝났다. 뒤로 가면 홈으로, 어디로 가든 아래에 남은 약관 화면까지 걷어낸다
  const later = () => leave(() => router.dismissTo('/home'));
  const leave = useConfirmLeave(false, later);
  const find = () => leave(() => router.dismissTo('/club'));
  const create = () =>
    leave(() => {
      router.dismissTo('/home');
      router.push('/clubs/new');
    });
  return (
    <Screen footer={<Button variant="secondary" label="나중에 하기" onPress={later} />}>
      <Header title="동아리 연결" onBack={later} right={<HeaderNote>3 / 3</HeaderNote>} />
      <View style={{ gap: space.sm }}>
        <Title>{'가입한 동아리가\n있으세요?'}</Title>
        <Sub>나중에 해도 돼요.</Sub>
      </View>
      <View>
        <Row title="동아리 찾기" sub="학교, 지역으로 검색" onPress={find} />
        <Row title="동아리 만들기" sub="새 동아리를 등록해요" onPress={create} />
      </View>
    </Screen>
  );
}
