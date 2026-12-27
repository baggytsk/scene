import { router } from 'expo-router';
import { Pressable, View } from 'react-native';
import { Button, Header, HeaderNote, Icon, Screen, Sub, Text, Title, type IconName } from '../../ui/kit';
import { useConfirmLeave } from '../../ui/leave';
import { color, radius, size, space, type } from '../../ui/tokens';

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
        <Title>{'가입한 동아리가\n있나요?'}</Title>
        <Sub>나중에 해도 돼요.</Sub>
      </View>
      <View style={{ gap: space.md }}>
        <Choice icon="search" title="동아리 찾기" sub="이름, 학교로 검색" onPress={find} />
        <Choice icon="plus" title="동아리 만들기" sub="새 동아리를 등록해요" onPress={create} />
      </View>
    </Screen>
  );
}

function Choice({ icon, title, sub, onPress }: { icon: IconName; title: string; sub: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => [{ flexDirection: 'row', alignItems: 'center', gap: space.lg, minHeight: 76, padding: 18, borderRadius: radius.xl, backgroundColor: color.surface }, pressed && { opacity: 0.7 }]}>
      <Icon name={icon} />
      <View style={{ flex: 1, gap: 2 }}>
        <Text style={type.rowTitle}>{title}</Text>
        <Text style={[type.rowSub, { color: color.sub }]}>{sub}</Text>
      </View>
      <Icon name="next" size={size.iconSm} color={color.faint} />
    </Pressable>
  );
}
