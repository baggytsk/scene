import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Image, Pressable, ScrollView, View } from 'react-native';
import { messageOf } from './api/errors';
import { pickPhotos, shrink, type PickedPhoto, type RawPhoto } from './photo';
import { ErrorText, Icon, Label, Text, notify } from './ui/kit';
import { color, radius, size, space, type } from './ui/tokens';

export const MAX_PHOTOS = 10;

type Item = {
  key: string;
  uri: string;
  /** 올릴 사진. 이미 붙어 있던 사진이면 없음 */
  raw?: RawPhoto;
  photoId?: string;
  state: 'waiting' | 'uploading' | 'failed' | 'done';
};

export type Photos = ReturnType<typeof usePhotos>;

/**
 * 사진 여러 장 (행사 포스터 · 동아리 글 · 사용 후 기록). 서버가 한 사람의 동시 업로드를 하나만 받으므로 한 장씩 차례로 올린다.
 * 저장 버튼을 누르기 전에 미리 올려 두고(붙이지 않은 사진은 서버가 하루 뒤 지운다), 저장에는 사진 ID만 보낸다.
 */
export function usePhotos(initial: { photoId: string; thumbnailUrl: string }[] = [], upload: (photo: PickedPhoto) => Promise<string>) {
  const [items, setItems] = useState<Item[]>(() =>
    initial.map((p) => ({ key: p.photoId, uri: p.thumbnailUrl, photoId: p.photoId, state: 'done' })),
  );
  const [error, setError] = useState<string>();
  const seq = useRef(0);
  const running = useRef(false);

  const next = items.find((p) => p.state === 'waiting');
  const busy = items.some((p) => p.state === 'uploading');
  useEffect(() => {
    if (!next?.raw || busy || running.current) return;
    running.current = true;
    const { key, raw } = next;
    // 그사이 뺀 사진이면 목록에 없어 아무 일도 없다
    const patch = (p: Partial<Item>) => setItems((list) => list.map((x) => (x.key === key ? { ...x, ...p } : x)));
    patch({ state: 'uploading' });
    void (async () => {
      try {
        const photoId = await upload(await shrink(raw));
        patch({ state: 'done', photoId });
      } catch (e) {
        setError(messageOf(e));
        patch({ state: 'failed' });
      } finally {
        running.current = false;
        // 올리던 사진을 뺐으면 상태가 그대로라 다음 장이 시작되지 않는다. 목록을 새로 만들어 깨운다
        setItems((list) => [...list]);
      }
    })();
  }, [items, next, busy, upload]);

  return {
    items,
    error,
    /** 아직 안 끝난 사진이 있나 */
    pending: items.some((p) => p.state === 'waiting' || p.state === 'uploading'),
    failed: items.some((p) => p.state === 'failed'),
    ids: items.flatMap((p) => (p.photoId ? [p.photoId] : [])),
    add: async () => {
      try {
        const picked = await pickPhotos(MAX_PHOTOS - items.length);
        setItems((list) => [...list, ...picked.map((raw): Item => ({ key: `new-${seq.current++}`, uri: raw.uri, raw, state: 'waiting' }))].slice(0, MAX_PHOTOS));
      } catch {
        notify('사진을 불러오지 못했어요');
      }
    },
    remove: (key: string) => setItems((list) => list.filter((p) => p.key !== key)),
    retry: (key: string) => {
      setError(undefined);
      setItems((list) => list.map((p) => (p.key === key ? { ...p, state: 'waiting' } : p)));
    },
  };
}

const THUMB = { width: 96, height: 120 };

/** name: '포스터' · '사진' */
export function PhotoField({ photos, name, note, low }: { photos: Photos; name: string; note?: string; /** 낮은 칸 (글쓰기) */ low?: boolean }) {
  const { items } = photos;
  if (!items.length) {
    return (
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`${name} 추가`}
        onPress={photos.add}
        style={{ height: low ? 80 : 120, borderRadius: radius.xl, backgroundColor: color.photoEmpty, alignItems: 'center', justifyContent: 'center', gap: space.sm }}
      >
        <Icon name="image" color={color.subStrong} />
        <Text style={[type.captionStrong, { color: color.subStrong }]}>{low ? `${name} 추가, 최대 ${MAX_PHOTOS}장` : `${name} 추가 (선택)`}</Text>
      </Pressable>
    );
  }
  return (
    <View style={{ gap: space.sm }}>
      <Label>{`${name} (선택, ${items.length}/${MAX_PHOTOS})`}</Label>
      <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: space.sm }}>
        {items.map((p, i) => (
          <View key={p.key}>
            <Image source={{ uri: p.uri }} accessibilityLabel={`${name} ${i + 1}`} style={{ ...THUMB, borderRadius: radius.md, backgroundColor: color.fillStrong, opacity: p.state === 'done' ? 1 : 0.5 }} />
            {p.state === 'waiting' || p.state === 'uploading' ? <ActivityIndicator color={color.text} style={{ position: 'absolute', top: 50, left: 38 }} /> : null}
            {p.state === 'failed' ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel={`${name} ${i + 1} 다시 올리기`}
                onPress={() => photos.retry(p.key)}
                style={{ position: 'absolute', left: 0, right: 0, bottom: 0, height: size.touch, alignItems: 'center', justifyContent: 'center', backgroundColor: color.dangerSoft, borderRadius: radius.md }}
              >
                <Text style={[type.labelStrong, { color: color.onDangerSoft }]}>다시 올리기</Text>
              </Pressable>
            ) : null}
            <Pressable
              accessibilityRole="button"
              accessibilityLabel={`${name} ${i + 1} 빼기`}
              hitSlop={8}
              onPress={() => photos.remove(p.key)}
              style={{ position: 'absolute', top: 4, right: 4, width: 28, height: 28, borderRadius: radius.pill, backgroundColor: color.scrim, alignItems: 'center', justifyContent: 'center' }}
            >
              <Icon name="close" size={size.iconXs} color={color.onPrimary} />
            </Pressable>
          </View>
        ))}
        {items.length < MAX_PHOTOS ? (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={`${name} 추가`}
            onPress={photos.add}
            style={{ ...THUMB, borderRadius: radius.md, backgroundColor: color.fill, alignItems: 'center', justifyContent: 'center', gap: space.xs }}
          >
            <Icon name="image" color={color.subStrong} />
            <Text style={[type.label, { color: color.subStrong }]}>추가</Text>
          </Pressable>
        ) : null}
      </ScrollView>
      {note ? <Text style={[type.caption, { color: color.sub }]}>{note}</Text> : null}
      <ErrorText>{photos.failed ? photos.error : undefined}</ErrorText>
    </View>
  );
}
