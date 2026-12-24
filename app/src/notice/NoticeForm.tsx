import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import { useMe } from '../auth/session';
import { Badge, Button, Empty, ErrorText, Field, Header, Loading, Note, Screen, SwitchRow, Title } from '../ui/kit';
import { useFormScroll } from '../ui/keyboard';
import { useConfirmLeave } from '../ui/leave';
import { space } from '../ui/tokens';
import type { ServiceNotice } from './api';
import { NoticeBody } from './NoticeBody';

type Draft = { title: string; body: string; important: boolean };

/**
 * S-65 공지 쓰기 → S-65B 미리보기. 고칠 때는 중요를 바꾸지 못하고 미리보기 없이 저장한다.
 * onSubmit은 저장한 뒤 화면을 옮길 함수를 돌려준다. 실패하면 던진다 (쓴 내용은 남는다)
 */
export function NoticeForm({ notice, onSubmit }: { notice?: ServiceNotice; onSubmit: (draft: Draft) => Promise<() => void> }) {
  const me = useMe();
  const [draft, setDraft] = useState<Draft>({ title: notice?.title ?? '', body: notice?.body ?? '', important: false });
  const [errors, setErrors] = useState<{ title?: string; body?: string; form?: string }>({});
  const [dirty, setDirty] = useState(false);
  const [preview, setPreview] = useState(false);
  const [busy, setBusy] = useState(false);
  const scroll = useFormScroll();
  const leave = useConfirmLeave(dirty, preview ? () => setPreview(false) : undefined);
  const heading = notice ? '공지 수정' : '서비스 공지';

  if (me.isPending) return <Loading />;
  if (!me.data?.serviceAdmin) {
    return (
      <Screen>
        <Header title={heading} />
        <Empty title="볼 수 없는 화면이에요" />
      </Screen>
    );
  }

  const set = (change: Partial<Draft>) => {
    setDirty(true);
    setDraft((d) => ({ ...d, ...change }));
    setErrors({});
  };
  const save = async () => {
    setBusy(true);
    setErrors({});
    try {
      leave(await onSubmit({ ...draft, title: draft.title.trim(), body: draft.body.trim() }));
    } catch (e) {
      const title = e instanceof ApiError ? e.fieldError('title') : undefined;
      const body = e instanceof ApiError ? e.fieldError('body') : undefined;
      setErrors({ title, body, form: title || body ? undefined : messageOf(e) });
      if (title || body) setPreview(false);
    } finally {
      setBusy(false);
    }
  };
  const next = () => {
    const title = draft.title.trim() ? undefined : '제목을 적어 주세요';
    const body = draft.body.trim() ? undefined : '본문을 적어 주세요';
    if (title || body) {
      setErrors({ title, body });
      scroll.toTop(true);
    } else if (notice) {
      void save();
    } else {
      setPreview(true);
    }
  };

  if (preview) {
    return (
      <Screen
        footer={
          <>
            <ErrorText>{errors.form}</ErrorText>
            <Button label="공지 올리기" onPress={save} busy={busy} />
            <Button variant="plain" label="돌아가서 고치기" onPress={() => setPreview(false)} disabled={busy} />
          </>
        }
      >
        <Header title="공지 미리보기" onBack={() => setPreview(false)} />
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          {draft.important ? (
            <View style={{ flexDirection: 'row' }}>
              <Badge label="중요" />
            </View>
          ) : null}
          <Title>{draft.title.trim()}</Title>
          <NoticeBody>{draft.body.trim()}</NoticeBody>
          <Note>
            {draft.important
              ? '회원 모두에게 알림이 가고, 올린 뒤에는 고칠 수 없어요. 틀리면 내리고 새로 올려야 해요.'
              : '알림 없이 전체 공지에만 올라가요. 꼭 알려야 하면 돌아가서 중요 공지를 켜 주세요.'}
          </Note>
        </ScrollView>
      </Screen>
    );
  }
  return (
    <Screen
      footer={
        scroll.typing ? undefined : (
          <>
            <ErrorText>{errors.form}</ErrorText>
            <Button label={notice ? '저장하기' : '미리 보기'} onPress={next} busy={busy} />
          </>
        )
      }
    >
      <Header title={heading} />
      <ScrollView {...scroll.scrollProps} keyboardDismissMode="on-drag" keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <Field onFocus={scroll.onFocus} label="제목" value={draft.title} onChangeText={(title) => set({ title })} error={errors.title} maxLength={100} />
        <Field onFocus={scroll.onFocus} label="본문" value={draft.body} onChangeText={(body) => set({ body })} error={errors.body} maxLength={5000} multiline />
        {notice ? (
          <Note>고친 시각이 함께 보이고, 알림은 다시 가지 않아요.</Note>
        ) : (
          <SwitchRow label="중요 공지" sub="회원 모두에게 알림. 약관, 처리방침이 바뀌면 꼭 켜 주세요" value={draft.important} onChange={(important) => set({ important })} />
        )}
      </ScrollView>
    </Screen>
  );
}
