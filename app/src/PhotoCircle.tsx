import { useState } from 'react';
import { Pressable, View } from 'react-native';
import { Avatar, Icon, Sheet, SheetMenuRow, Text, afterSheet } from './ui/kit';
import { color, radius, size, space, type } from './ui/tokens';

/** 프로필 사진 고르기: 동그란 사진 + 카메라 배지. onRemove가 있으면 시트(ST-03)에서 고르거나 뺀다 */
export function PhotoCircle({ uri, name, label = uri ? '사진 바꾸기' : '사진 추가 (선택)', onPress, onRemove, removeLabel = '기본 사진으로 바꾸기' }: { uri?: string | null; name: string; label?: string; onPress: () => void; onRemove?: () => void; removeLabel?: string }) {
  const [asking, setAsking] = useState(false);
  return (
    <>
      <Pressable accessibilityRole="button" accessibilityLabel={label} onPress={onRemove ? () => setAsking(true) : onPress} style={{ alignSelf: 'center', alignItems: 'center', gap: space.md }}>
        <View>
          <Avatar uri={uri} name={name} size={size.avatarLg} />
          <View style={{ position: 'absolute', right: -6, bottom: -6, width: size.touch, height: size.touch, borderRadius: radius.pill, borderWidth: 3, borderColor: color.bg, backgroundColor: color.primary, alignItems: 'center', justifyContent: 'center' }}>
            <Icon name="camera" size={size.iconSm} color={color.onPrimary} />
          </View>
        </View>
        <Text style={[type.labelStrong, { color: color.sub }]}>{label}</Text>
      </Pressable>
      {asking && onRemove ? (
        <Sheet title="프로필 사진" onClose={() => setAsking(false)}>
          <View>
            <SheetMenuRow
              label="앨범에서 고르기"
              onPress={() => {
                setAsking(false);
                afterSheet(onPress);
              }}
            />
            <SheetMenuRow
              label={removeLabel}
              onPress={() => {
                setAsking(false);
                onRemove();
              }}
            />
            <SheetMenuRow last label="닫기" onPress={() => setAsking(false)} />
          </View>
        </Sheet>
      ) : null}
    </>
  );
}
