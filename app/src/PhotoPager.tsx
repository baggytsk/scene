import { useState } from 'react';
import { Image, Modal, Pressable, ScrollView, StyleSheet, View, useWindowDimensions } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Icon, Text } from './ui/kit';
import { color, radius, size, space, type } from './ui/tokens';

/** 사진 넘기기 (행사 포스터 · 동아리 글). 세로 · 가로 사진이 잘리지 않게 자리 안에 맞춘다. full은 틀 없이 크게 (크게 보기) */
export function PhotoPager({ photos, label, full, onError }: { photos: { photoId: string; url: string }[]; label: string; full?: boolean; onError?: (url: string) => void }) {
  const [width, setWidth] = useState(0);
  const [page, setPage] = useState(0);
  const screen = useWindowDimensions().height;
  if (!photos.length) return null;
  return (
    <View onLayout={(e) => setWidth(e.nativeEvent.layout.width)} style={full ? null : { borderRadius: radius.xl, overflow: 'hidden', backgroundColor: color.fillStrong }}>
      <ScrollView
        horizontal
        pagingEnabled
        showsHorizontalScrollIndicator={false}
        scrollEventThrottle={32}
        onScroll={(e) => width && setPage(Math.round(e.nativeEvent.contentOffset.x / width))}
      >
        {photos.map((p, i) => (
          <Image
            key={p.photoId}
            source={{ uri: p.url }}
            resizeMode="contain"
            onError={() => onError?.(p.url)}
            accessibilityLabel={`${label} ${i + 1} / ${photos.length}`}
            style={{ width, height: full ? Math.min(width * 1.5, screen * 0.75) : width }}
          />
        ))}
      </ScrollView>
      {photos.length > 1 ? (
        <View style={{ position: 'absolute', right: space.md, bottom: space.md, backgroundColor: color.scrim, borderRadius: radius.pill, paddingHorizontal: space.md, paddingVertical: space.xs }}>
          <Text style={[type.caption, { color: color.onPrimary }]}>{`${page + 1} / ${photos.length}`}</Text>
        </View>
      ) : null}
    </View>
  );
}

/** 사진 크게 보기 (행사 포스터 · 동아리 대표 사진). 바탕이나 ×를 누르면 닫힌다 */
export function PhotoViewer({ photos, label, onClose }: { photos: { photoId: string; url: string }[]; label: string; onClose: () => void }) {
  const top = useSafeAreaInsets().top;
  return (
    <Modal visible animationType="fade" onRequestClose={onClose}>
      <View style={{ flex: 1, justifyContent: 'center', backgroundColor: color.primary }}>
        <Pressable accessible={false} style={StyleSheet.absoluteFill} onPress={onClose} />
        <PhotoPager full photos={photos} label={label} />
        <Pressable accessibilityRole="button" accessibilityLabel="닫기" hitSlop={8} onPress={onClose} style={{ position: 'absolute', top: top + space.md, right: space.lg, width: size.touch, height: size.touch, alignItems: 'center', justifyContent: 'center' }}>
          <Icon name="close" color={color.onPrimary} />
        </Pressable>
      </View>
    </Modal>
  );
}
