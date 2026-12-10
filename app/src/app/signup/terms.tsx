import { useQuery } from '@tanstack/react-query';
import { router } from 'expo-router';
import * as WebBrowser from 'expo-web-browser';
import { useState } from 'react';
import { Text, View } from 'react-native';
import { api } from '../../api/client';
import { apiError, messageOf } from '../../api/errors';
import { signupDraft } from '../../auth/signupDraft';
import { Button, Check, ErrorText, Loading, Screen, Sub, Title, colors } from '../../ui/kit';

/** S-03 약관 동의 (가입 1/2). 목록 · 버전은 서버가 정한다 */
export default function Terms() {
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
    <Screen>
      <Title>약관 동의</Title>
      <Sub>서비스 이용을 위해 동의가 필요합니다</Sub>
      <Check
        label="전체 동의"
        checked={all}
        onToggle={() => setChecked(all ? new Set() : new Set(items.map((t) => t.type)))}
      />
      <View style={{ height: 1, backgroundColor: colors.line }} />
      {items.map((t) => (
        <Check
          key={t.type}
          label={`${t.title} (${t.required ? '필수' : '선택'})`}
          checked={checked.has(t.type)}
          onToggle={() => toggle(t.type)}
          right={
            /^https?:\/\//.test(t.url) ? (
              <Text style={{ color: colors.sub }} onPress={() => WebBrowser.openBrowserAsync(t.url)}>
                보기
              </Text>
            ) : null
          }
        />
      ))}
      <View style={{ flex: 1 }} />
      <Button label="다음" onPress={next} disabled={!requiredDone} />
    </Screen>
  );
}
