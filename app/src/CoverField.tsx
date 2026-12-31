import { Image, Pressable, View } from 'react-native';
import { Icon, Text } from './ui/kit';
import { color, radius, space, type } from './ui/tokens';

/** 대표 사진 고르기 (동아리). 회색 면을 누르면 앨범 */
export function CoverField({ uri, onPress }: { uri?: string; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={uri ? '대표 사진 바꾸기' : '대표 사진 추가'} onPress={onPress}>
      {uri ? (
        <Image source={{ uri }} style={{ width: '100%', height: 160, borderRadius: radius.xl }} />
      ) : (
        <View style={{ height: 160, borderRadius: radius.xl, backgroundColor: color.photoEmpty, alignItems: 'center', justifyContent: 'center', gap: space.sm }}>
          <Icon name="image" color={color.subStrong} />
          <Text style={[type.captionStrong, { color: color.subStrong }]}>대표 사진 추가 (선택)</Text>
        </View>
      )}
    </Pressable>
  );
}
