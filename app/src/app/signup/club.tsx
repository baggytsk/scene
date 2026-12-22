import { router } from 'expo-router';
import { View } from 'react-native';
import { Button, Screen, Sub, Title } from '../../ui/kit';

/** S-05 동아리 연결 (가입 직후 한 번) */
export default function ConnectClub() {
  return (
    <Screen footer={<>
<Button label="동아리 찾기" onPress={() => router.replace('/club')} />
<Button variant="plain" label="나중에 하기" onPress={() => router.replace('/home')} />
</>}>
      <View style={{ flex: 1, justifyContent: 'center', gap: 8 }}>
        <Title>가입하신 동아리가 있으신가요?</Title>
        <Sub>나중에 설정해도 됩니다</Sub>
      </View>
    </Screen>
  );
}
