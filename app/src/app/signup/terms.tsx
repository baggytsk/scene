import { router, useNavigation, usePreventRemove } from 'expo-router';
import * as WebBrowser from 'expo-web-browser';
import { useState } from 'react';
import { View } from 'react-native';
import { messageOf } from '../../api/errors';
import { signupDraft } from '../../auth/signupDraft';
import { hasPage, useTerms } from '../../auth/terms';
import { Button, Check, ErrorState, Header, HeaderNote, Loading, Screen, Text, Title, confirm } from '../../ui/kit';
import { color, space, type } from '../../ui/tokens';

/** S-03 약관 동의 (가입 1/3). 목록 · 버전은 서버가 정한다. 동그라미는 동의, 글은 약관 전문 */
export default function Terms() {
  const leave = useConfirmLeave();
  const terms = useTerms();
  const [checked, setChecked] = useState<Set<string>>(new Set());

  if (terms.isPending) {
    return <Loading />;
  }
  if (terms.isError) {
    return (
      <Screen>
        <Header title="약관 동의" onBack={leave} />
        <ErrorState message={messageOf(terms.error)} onRetry={() => terms.refetch()} />
      </Screen>
    );
  }

  const items = terms.data;
  const all = items.every((t) => checked.has(t.type));
  const requiredDone = items.filter((t) => t.required).every((t) => checked.has(t.type));
  const toggle = (code: string) =>
    setChecked((prev) => {
      const next = new Set(prev);
      if (next.has(code)) next.delete(code);
      else next.add(code);
      return next;
    });

  const next = () => {
    signupDraft.setAgreements(items.filter((t) => checked.has(t.type)).map((t) => ({ type: t.type, version: t.version })));
    router.push('/signup/profile');
  };

  return (
    <Screen footer={<Button label="다음" onPress={next} disabled={!requiredDone} />}>
      <Header title="약관 동의" onBack={leave} right={<HeaderNote>1 / 3</HeaderNote>} />
      <Title>동의가 필요해요</Title>
      <View style={{ gap: 10, paddingTop: space.md }}>
        <Check label="전체 동의" checked={all} onToggle={() => setChecked(all ? new Set() : new Set(items.map((t) => t.type)))} />
        {items.map((t) => (
          <Check
            key={t.type}
            label={`${t.title} (${t.required ? '필수' : '선택'})`}
            checked={checked.has(t.type)}
            onToggle={() => toggle(t.type)}
            onLabel={hasPage(t.url) ? () => WebBrowser.openBrowserAsync(t.url) : undefined}
          />
        ))}
      </View>
      {items.some((t) => hasPage(t.url)) ? <Text style={[type.rowSub, { color: color.sub }]}>항목을 누르면 약관 전문을 볼 수 있어요.</Text> : null}
    </Screen>
  );
}

/**
 * 가입 첫 화면에서 뒤로 가면 아래에 깔린 탭(둘러보기)으로 가지 않고, 확인 뒤 가입 값을 지우고 로그인으로.
 * 앞으로 가는 이동은 그대로 보낸다
 */
function useConfirmLeave() {
  const navigation = useNavigation();
  const ask = () =>
    void confirm('가입을 그만둘까요?', '동의한 내용은 저장되지 않아요.', '그만두기').then((ok) => {
      if (ok) {
        signupDraft.clear();
        router.replace('/login');
      }
    });
  usePreventRemove(true, ({ data }) => {
    const kind = data.action.type;
    if (kind !== 'GO_BACK' && kind !== 'POP') {
      navigation.dispatch(data.action);
    } else {
      ask();
    }
  });
  return ask;
}
