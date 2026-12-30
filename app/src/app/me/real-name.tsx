import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Redirect } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { api } from '../../api/client';
import { ApiError, messageOf } from '../../api/errors';
import { ME_KEY, useMe, type Me } from '../../auth/session';
import { unwrap } from '../../club/api';
import { Button, ErrorState, Field, Header, Loading, Note, Screen, confirm, goBackOr } from '../../ui/kit';
import { useFormScroll } from '../../ui/keyboard';
import { useConfirmLeave } from '../../ui/leave';
import { space } from '../../ui/tokens';
import { ProfileShell } from '../../me/ProfileShell';
import { isWeb } from '../../auth/tokens';

/** S-51C 실명. 한 번만 고칠 수 있어 다른 칸과 따로 저장한다 */
export default function RealName() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) {
    // 회원 정보를 읽지 못한 것과 로그인하지 않은 것은 다르다
    if (me.isError) {
      return (
        <ProfileShell><Screen wide={isWeb}>
          <Header title="실명" onBack={back} />
          <ErrorState message={messageOf(me.error)} onRetry={() => void me.refetch()} />
        </Screen></ProfileShell>
      );
    }
    return <Redirect href="/login" />;
  }
  return <Form me={me.data} />;
}

const back = () => goBackOr('/me/profile');

function Form({ me }: { me: Me }) {
  const client = useQueryClient();
  const [typed, setTyped] = useState<string>();
  const name = typed ?? me.realName ?? '';
  const next = name.trim();
  const changed = next !== (me.realName ?? '');
  // 앞 서버의 회원 정보에는 이 칸이 없다. 고칠 수 있는 것으로 보고 입력받으면 저장할 때만 막힌다
  const editable: boolean | undefined = me.realNameEditable;
  const leave = useConfirmLeave(changed && editable === true);
  const scroll = useFormScroll();
  const save = useMutation({
    mutationFn: () => unwrap(api.PUT('/me/real-name', { body: { realName: next } })),
    onSettled: () => Promise.all([client.invalidateQueries({ queryKey: ME_KEY }), client.invalidateQueries({ queryKey: ['club'] })]),
  });
  const submit = async () => {
    const ok = me.realName
      ? await confirm('실명을 고칠까요?', '실명은 한 번만 고칠 수 있어요.', '고치기', 'primary')
      : await confirm('실명을 저장할까요?', '저장한 뒤에는 한 번만 고칠 수 있어요.', '저장하기', 'primary');
    if (!ok) return;
    save.mutate(undefined, { onSuccess: () => leave(back) });
  };
  const error = save.error ? ((save.error instanceof ApiError ? save.error.fieldError('realName') : undefined) ?? messageOf(save.error)) : undefined;
  return (
    <ProfileShell><Screen wide={isWeb} footer={editable ? <Button label="저장하기" onPress={submit} busy={save.isPending} disabled={!changed || !next} /> : undefined}>
      <Header title="실명" onBack={back} />
      <ScrollView {...scroll.scrollProps} showsVerticalScrollIndicator={false} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        {/* 받는 사람은 개인정보처리방침 3절과 같은 범위다 */}
        <Note>가입을 신청한 동아리의 운영진과 부원 관리 권한자, 실명을 받기로 한 행사의 주최자에게만 보여요.</Note>
        <View style={editable ? undefined : { opacity: 0.55 }}>
          <Field
            label="실명"
            value={name}
            onChangeText={(v) => {
              setTyped(v);
              save.reset();
            }}
            error={error}
            hint={editable === undefined ? '지금 버전에서는 고칠 수 없어요' : !editable ? '이미 고친 적이 있어 바꿀 수 없어요' : me.realName ? '한 번만 고칠 수 있어요' : undefined}
            editable={editable === true}
            accessibilityState={{ disabled: editable !== true }}
            autoComplete="name"
            onFocus={scroll.onFocus}
          />
        </View>
      </ScrollView>
    </Screen></ProfileShell>
  );
}
