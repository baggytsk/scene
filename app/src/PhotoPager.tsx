import { useState } from 'react';
import { Image, ScrollView, View } from 'react-native';
import { Text } from './ui/kit';
import { color, radius, space, type } from './ui/tokens';

/** 사진 넘기기 (행사 포스터 · 동아리 글). 세로 · 가로 사진이 잘리지 않게 자리 안에 맞춘다 */
export function PhotoPager({ photos, label, onError }: { photos: { photoId: string; url: string }[]; label: string; onError?: (url: string) => void }) {
  const [width, setWidth] = useState(0);
  const [page, setPage] = useState(0);
  if (!photos.length) return null;
  return (
    <View onLayout={(e) => setWidth(e.nativeEvent.layout.width)} style={{ borderRadius: radius.lg, overflow: 'hidden', backgroundColor: color.fillStrong }}>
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
            style={{ width, height: width }}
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
