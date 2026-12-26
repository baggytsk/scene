import { router, useIsFocused } from 'expo-router';
import * as WebBrowser from 'expo-web-browser';
import { useState } from 'react';
import { View } from 'react-native';
import { messageOf } from '../../api/errors';
import { signupDraft } from '../../auth/signupDraft';
import { hasPage, useTerms } from '../../auth/terms';
import { Button, Check, ErrorState, Header, HeaderNote, Loading, Note, Screen, Title, confirm } from '../../ui/kit';
import { useConfirmLeave } from '../../ui/leave';
import { space } from '../../ui/tokens';

/** S-03 약관 동의 (가입 1/3). 목록 · 버전은 서버가 정한다. 동그라미는 동의, 글은 약관 전문 */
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
    signupDraft.setDeadlineAlert(deadlineAlert);
    router.push('/signup/profile');
  };

  return (
    <Screen footer={<Button label="다음, 프로필 입력" onPress={next} disabled={!requiredDone} />}>
      <Header title="약관 동의" onBack={askLeave} right={<HeaderNote>1 / 3</HeaderNote>} />
      <Title>동의가 필요해요</Title>
      <View style={{ gap: 9, paddingTop: space.md }}>
        <Check label="필수 항목 모두 동의" checked={all} onToggle={() => setChecked(all ? new Set() : new Set(items.map((t) => t.type)))} />
        {items.map((t) => (
          <Check
            key={t.type}
            label={`${t.title} (${t.required ? '필수' : '선택'})`}
            checked={checked.has(t.type)}
            onToggle={() => toggle(t.type)}
            onLabel={hasPage(t.url) ? () => WebBrowser.openBrowserAsync(t.url) : undefined}
          />
        ))}
        <Check label="스크랩한 행사의 마감 알림 (선택)" sub="신청 마감 하루 전부터 한 번 알려 드려요. 나중에 알림 설정에서 바꿀 수 있어요" checked={deadlineAlert} onToggle={() => setDeadlineAlert(!deadlineAlert)} />
      </View>
      {items.some((t) => hasPage(t.url)) ? <Note>체크는 왼쪽 원을, 전문은 항목 이름을 눌러 볼 수 있어요.</Note> : null}
    </Screen>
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
