import { StyleSheet, View, type StyleProp, type ViewStyle } from 'react-native';
import { Text } from '../ui/kit';
import { color, space, type } from '../ui/tokens';
import type { Mark } from './display';

const LOOK = {
  on: { box: color.ableSoft, text: color.able },
  hot: { box: color.hotSoft, text: color.hot },
  off: { box: color.badgeSoft, text: color.subStrong },
  mark: { box: color.primary, text: color.onPrimary },
} as const;

/** 행사의 지금 상황. 상세는 크게, 목록은 작게 */
export function EventMarks({ marks, small, style }: { marks: Mark[]; small?: boolean; style?: StyleProp<ViewStyle> }) {
  if (!marks.length) return null;
  return (
    <View style={[{ flexDirection: 'row', flexWrap: 'wrap', gap: small ? space.xs : 6 }, style]}>
      {marks.map((m) => (
        <View key={m.label} style={[styles.box, small && styles.small, { backgroundColor: LOOK[m.tone].box }]}>
          <Text style={[small ? type.micro : type.captionStrong, { color: LOOK[m.tone].text }]}>{m.label}</Text>
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  box: { minHeight: 28, justifyContent: 'center', paddingHorizontal: 10, paddingVertical: 2, borderRadius: 8 },
  small: { minHeight: 24, paddingHorizontal: 7 },
});
