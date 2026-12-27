import { router, useIsFocused } from 'expo-router';
import * as WebBrowser from 'expo-web-browser';
import { useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { signupDraft } from '../../auth/signupDraft';
import { hasPage, useTerms } from '../../auth/terms';
import { Button, Check, ErrorState, Header, HeaderNote, Loading, Screen, Text, Title, confirm } from '../../ui/kit';
import { useConfirmLeave } from '../../ui/leave';
import { color, radius, size, space, type } from '../../ui/tokens';

/** S-03 약관 동의 (가입 1/3). 목록 · 버전은 서버가 정한다. 한 번에 동의는 필수만 켜고, 선택 알림은 따로 누른다 */
export default function Terms() {
  const askLeave = useAskLeave();
  const terms = useTerms();
  const [checked, setChecked] = useState<Set<string>>(new Set());
  const [deadlineAlert, setDeadlineAlert] = useState(false);

  if (terms.isPending) {
    return <Loading />;
  }
  if (terms.isError) {
    return (
      <Screen>
        <Header title="약관 동의" onBack={askLeave} />
        <ErrorState message={messageOf(terms.error)} onRetry={() => terms.refetch()} />
      </Screen>
    );
  }

  const items = terms.data;
  const required = items.filter((t) => t.required).map((t) => t.type);
  const requiredDone = required.every((t) => checked.has(t));
  const toggle = (code: string) =>
    setChecked((prev) => {
      const next = new Set(prev);
      if (next.has(code)) next.delete(code);
      else next.add(code);
      return next;
    });

  const next = () => {
    signupDraft.setAgreements(items.filter((t) => checked.has(t.type)).map((t) => ({ type: t.type, version: t.version })));
    signupDraft.setDeadlineAlert(deadlineAlert);
    router.push('/signup/profile');
  };

  return (
    <Screen footer={<Button label="다음" onPress={next} disabled={!requiredDone} />}>
      <Header title="약관 동의" onBack={askLeave} right={<HeaderNote>1 / 3</HeaderNote>} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.lg, paddingBottom: space.lg }}>
        <Title>{'필수 약관에\n동의해 주세요'}</Title>
        <View style={{ borderRadius: radius.xl, backgroundColor: color.surface, paddingHorizontal: space.lg, paddingVertical: space.sm }}>
          <Check label="필수 항목 모두 동의" checked={requiredDone} onToggle={() => setChecked((prev) => new Set(requiredDone ? [...prev].filter((t) => !required.includes(t as (typeof required)[number])) : [...prev, ...required]))} />
        </View>
        <View style={{ gap: space.xs, paddingHorizontal: space.lg }}>
          {items.map((t) => (
            <Check
              key={t.type}
              label={`${t.title} (${t.required ? '필수' : '선택'})`}
              checked={checked.has(t.type)}
              onToggle={() => toggle(t.type)}
              right={hasPage(t.url) ? <PageLink name={t.title} url={t.url} /> : undefined}
            />
          ))}
          <Check label="스크랩한 행사의 마감 알림 (선택)" sub="신청 마감 하루 전부터 한 번 알려 드려요. 나중에 알림 설정에서 바꿀 수 있어요" checked={deadlineAlert} onToggle={() => setDeadlineAlert(!deadlineAlert)} />
        </View>
      </ScrollView>
    </Screen>
  );
}

/** 약관 전문을 브라우저 창으로 */
function PageLink({ name, url }: { name: string; url: string }) {
  return (
    <Pressable accessibilityRole="link" accessibilityLabel={`${name} 전문 보기`} onPress={() => void WebBrowser.openBrowserAsync(url)} style={{ minWidth: size.touch, height: size.touch, alignItems: 'flex-end', justifyContent: 'center' }}>
      <Text style={[type.captionStrong, { color: color.sub }]}>보기</Text>
    </Pressable>
  );
}

/**
 * 가입 첫 화면에서 뒤로 가면 아래에 깔린 탭(둘러보기)으로 가지 않고, 확인 뒤 가입 값을 지우고 로그인으로.
 * 가입 3/3까지 이 화면이 아래에 남아 있으므로, 보일 때만 막는다
 */
function useAskLeave() {
  const ask = () =>
    void confirm('가입을 그만둘까요?', '동의한 내용은 저장되지 않아요.', '그만두기').then((ok) => {
      if (ok) {
        leave(() => {
          signupDraft.clear();
          router.replace('/login');
        });
      }
    });
  const leave = useConfirmLeave(false, useIsFocused() ? ask : undefined);
  return ask;
}
