import { useState, type ReactNode } from 'react';
import { Image, Pressable, RefreshControl, ScrollView, StyleSheet, View, type NativeScrollEvent, type NativeSyntheticEvent } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Header, HeaderAction, Icon, IconButton, Screen, Text, type IconName } from '../ui/kit';
import { color, radius, size, space, type } from '../ui/tokens';
import { useLightStatusBar } from '../ui/useLightStatusBar';

type Action = { /** 없으면 글로 */ icon?: IconName; label: string; onPress: () => void };

/** 흰 면이 사진 위로 올라오는 높이 */
const OVER = 24;

/**
 * 동아리의 사진 머리 화면 (앱). 대표 사진이 화면 위 끝까지 차고, 아래 내용이 둥근 모서리로 겹쳐 올라온다.
 * 사진이 없으면 보통 머리글과 이름부터 시작한다. 내리면 위에 이름이 붙는다
 */
export function HeroPage({ photo, preview, name, sub, onBack, actions, tab, footer, onPhoto, onRefresh, children }: {
  photo?: string | null;
  /** 큰 사진이 오기 전에 깔아 두는 작은 사진 */
  preview?: string | null;
  name: string;
  sub: ReactNode;
  onBack: () => void;
  actions: Action[];
  /** 탭 안의 화면 */
  tab?: boolean;
  footer?: ReactNode;
  onPhoto?: () => void;
  onRefresh: () => void;
  children: ReactNode;
}) {
  const top = useSafeAreaInsets().top;
  const [failed, setFailed] = useState<string[]>([]);
  const [stuck, setStuck] = useState(false);
  const uris = [...new Set([preview, photo])].filter((uri): uri is string => !!uri && !failed.includes(uri));
  const hero = uris.length > 0;
  const height = size.cover + Math.max(0, top - space.page);

  useLightStatusBar(hero && !stuck, tab);

  const plain = (
    <View style={{ flexDirection: 'row', alignItems: 'center' }}>
      {actions.map((a) => (a.icon ? <IconButton key={a.label} icon={a.icon} name={a.label} onPress={a.onPress} /> : <HeaderAction key={a.label} label={a.label} onPress={a.onPress} />))}
    </View>
  );
  return (
    <Screen tab={tab} bare={hero} footer={footer}>
      {hero ? null : <Header title="" onBack={onBack} right={plain} />}
      <ScrollView
        style={{ flex: 1, marginHorizontal: -space.page }}
        showsVerticalScrollIndicator={false}
        contentContainerStyle={{ paddingBottom: space.xxl }}
        scrollEventThrottle={32}
        onScroll={(s: NativeSyntheticEvent<NativeScrollEvent>) => setStuck(s.nativeEvent.contentOffset.y > height - OVER - top - size.touch)}
        refreshControl={<RefreshControl refreshing={false} onRefresh={onRefresh} />}
      >
        {hero ? (
          <Pressable accessibilityRole={onPhoto ? 'imagebutton' : undefined} accessibilityLabel={onPhoto ? '대표 사진 크게 보기' : undefined} disabled={!onPhoto} onPress={onPhoto} style={{ height, backgroundColor: color.photoEmpty }}>
            {uris.map((uri) => (
              <Image key={uri} source={{ uri }} accessible={false} onError={() => setFailed((list) => [...list, uri])} style={StyleSheet.absoluteFill} />
            ))}
            <View pointerEvents="none" style={[styles.shade, { height: top + 72 }]} />
          </Pressable>
        ) : null}
        <View style={[{ gap: space.xl, paddingHorizontal: space.page }, hero && styles.sheet]}>
          <View style={{ gap: 2 }}>
            <Text accessibilityRole="header" style={type.title}>
              {name}
            </Text>
            {sub}
          </View>
          {children}
        </View>
      </ScrollView>
      {hero && !stuck ? (
        <View pointerEvents="box-none" style={[styles.nav, { top: top + space.xs }]}>
          <Over icon="back" label="뒤로" onPress={onBack} />
          <View style={{ flexDirection: 'row', gap: space.sm }}>
            {actions.map((a) => (
              <Over key={a.label} {...a} />
            ))}
          </View>
        </View>
      ) : null}
      {hero && stuck ? (
        <View style={[styles.stuck, { paddingTop: top }]}>
          <IconButton icon="back" name="뒤로" onPress={onBack} />
          <Text style={[type.rowTitle, { flex: 1 }]} numberOfLines={1}>
            {name}
          </Text>
          {plain}
        </View>
      ) : null}
    </Screen>
  );
}

/** 사진 위의 버튼 */
function Over({ icon, label, onPress }: Action) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={label} onPress={onPress} style={({ pressed }) => [styles.over, !icon && { paddingHorizontal: space.lg }, pressed && { opacity: 0.7 }]}>
      {icon ? <Icon name={icon} size={size.iconMd} color={color.onPrimary} /> : <Text style={[type.labelStrong, { color: color.onPrimary }]}>{label}</Text>}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  shade: { position: 'absolute', top: 0, left: 0, right: 0, experimental_backgroundImage: color.coverShade },
  sheet: { marginTop: -OVER, paddingTop: space.xl, borderTopLeftRadius: radius.sheet, borderTopRightRadius: radius.sheet, backgroundColor: color.bg },
  nav: { position: 'absolute', left: space.lg, right: space.lg, flexDirection: 'row', justifyContent: 'space-between' },
  over: { minWidth: size.touch, height: size.touch, borderRadius: radius.pill, backgroundColor: color.overPhotoStrong, alignItems: 'center', justifyContent: 'center' },
  stuck: { position: 'absolute', top: 0, left: 0, right: 0, flexDirection: 'row', alignItems: 'center', paddingHorizontal: space.sm, backgroundColor: color.bg, borderBottomWidth: 1, borderBottomColor: color.line },
});
