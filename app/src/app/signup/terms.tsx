import { useQuery } from '@tanstack/react-query';
import { router, useNavigation, usePreventRemove } from 'expo-router';
import * as WebBrowser from 'expo-web-browser';
import { useState } from 'react';
import { View } from 'react-native';
import { api } from '../../api/client';
import { apiError, messageOf } from '../../api/errors';
import { signupDraft } from '../../auth/signupDraft';
import { Button, Check, ErrorText, Loading, Screen, Sub, Text, Title, confirm } from '../../ui/kit';
import { color } from '../../ui/tokens';

/** S-03 약관 동의 (가입 1/2). 목록 · 버전은 서버가 정한다 */
export default function Terms() {
  useConfirmLeave();
  const terms = useQuery({
    queryKey: ['terms'],
    queryFn: async () => {
      const { data, error, response } = await api.GET('/terms');
      if (!data) {
        throw apiError(error, response);
      }
      return data;
    },
  });
  const [checked, setChecked] = useState<Set<string>>(new Set());

  if (terms.isPending) {
    return <Loading />;
  }
  if (terms.isError) {
    return (
      <Screen>
        <ErrorText>{messageOf(terms.error)}</ErrorText>
        <Button label="다시 시도" onPress={() => terms.refetch()} />
      </Screen>
    );
  }

  const items = terms.data;
  const all = items.every((t) => checked.has(t.type));
  const requiredDone = items.filter((t) => t.required).every((t) => checked.has(t.type));
  const toggle = (type: string) =>
    setChecked((prev) => {
      const next = new Set(prev);
      if (next.has(type)) next.delete(type);
      else next.add(type);
      return next;
    });

  const next = () => {
    signupDraft.setAgreements(items.filter((t) => checked.has(t.type)).map((t) => ({ type: t.type, version: t.version })));
    router.push('/signup/profile');
  };

  return (
    <Screen footer={<Button label="다음" onPress={next} disabled={!requiredDone} />}>
      <Title>약관 동의</Title>
      <Sub>서비스 이용을 위해 동의가 필요합니다</Sub>
      <Check
        label="전체 동의"
        checked={all}
        onToggle={() => setChecked(all ? new Set() : new Set(items.map((t) => t.type)))}
      />
      <View style={{ height: 1, backgroundColor: color.line }} />
      {items.map((t) => (
        <Check
          key={t.type}
          label={`${t.title} (${t.required ? '필수' : '선택'})`}
          checked={checked.has(t.type)}
          onToggle={() => toggle(t.type)}
          right={
            /^https?:\/\//.test(t.url) ? (
              <Text style={{ color: color.sub }} onPress={() => WebBrowser.openBrowserAsync(t.url)}>
                보기
              </Text>
            ) : null
          }
        />
      ))}
      <View style={{ flex: 1 }} />
    </Screen>
  );
}

/**
 * 가입 첫 화면에서 뒤로 가면 아래에 깔린 탭(둘러보기)으로 가지 않고, 확인 뒤 가입 값을 지우고 로그인으로.
 * 앞으로 가는 이동은 그대로 보낸다
 */
function useConfirmLeave() {
  const navigation = useNavigation();
  usePreventRemove(true, ({ data }) => {
    const type = data.action.type;
    if (type !== 'GO_BACK' && type !== 'POP') {
      navigation.dispatch(data.action);
      return;
    }
    void confirm('가입을 그만둘까요?', '동의한 내용은 저장되지 않아요.', '그만두기').then((ok) => {
      if (ok) {
        signupDraft.clear();
        router.replace('/login');
      }
    });
  });
}
