import type { ReactNode } from 'react';
import { Platform, Pressable, View, useWindowDimensions } from 'react-native';
import { Text } from './kit';
import { color, space, type } from './tokens';

/** 웹의 넓은 화면인지. 앱에서는 늘 거짓이라 앱 모양은 그대로다 */
export function useWebOver(width = 1023) {
  const now = useWindowDimensions().width;
  return Platform.OS === 'web' && now > width;
}

/** 칸 하나: 정한 너비 또는 나눠 갖는 몫(flex) */
export type Column = { label: string; width?: number; flex?: number };

const cell = (c: Column, last: boolean) => [c.width ? { width: c.width } : { flex: c.flex ?? 1, minWidth: 0 }, last && ({ flexDirection: 'row', justifyContent: 'flex-end' } as const)];
const line = { flexDirection: 'row', alignItems: 'center', gap: space.md, borderBottomWidth: 1 } as const;

/** 넓은 웹 목록의 머리줄 */
export function TableHead({ columns }: { columns: readonly Column[] }) {
  return (
    <View style={[line, { minHeight: 40, borderBottomColor: color.lineStrong }]}>
      {columns.map((c, i) => (
        <View key={c.label} style={cell(c, i === columns.length - 1)}>
          <Text style={[type.captionStrong, { color: color.sub }]}>{c.label}</Text>
        </View>
      ))}
    </View>
  );
}

/** 넓은 웹 목록의 한 줄. 첫 칸은 굵게 */
export function TableRow({ columns, cells, name, onPress }: { columns: readonly Column[]; cells: ReactNode[]; /** 화면 읽기에 읽힐 이름 */ name?: string; onPress?: () => void }) {
  return (
    <Pressable
      accessibilityRole={onPress ? 'button' : undefined}
      accessibilityLabel={onPress ? name : undefined}
      disabled={!onPress}
      onPress={onPress}
      style={({ pressed }) => [line, { minHeight: 56, paddingVertical: space.sm, borderBottomColor: color.line }, pressed && { opacity: 0.7 }]}
    >
      {cells.map((c, i) => (
        <View key={columns[i].label} style={cell(columns[i], i === columns.length - 1)}>
          {typeof c === 'string' ? (
            <Text style={i ? [type.caption, { color: color.sub }] : type.bodyStrong} numberOfLines={2}>
              {c}
            </Text>
          ) : (
            c
          )}
        </View>
      ))}
    </Pressable>
  );
}
