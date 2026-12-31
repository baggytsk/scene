import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { useEffect, useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { rememberReturn } from '../../../auth/returnTo';
import { useMe, useRefreshMe } from '../../../auth/session';
import { useApply, useClub, useJoinQuestions } from '../../../club/api';
import { AnswerFields, answersOf, missingAnswers } from '../../../event/AnswerFields';
import { askAfterAction } from '../../../notification/push';
import { REGIONS } from '../../../club/codes';
import { ClubRow, recruitBadge } from '../../../club/ClubRow';
import { Finished, KeyValue } from '../../../ui/blocks';
import { Button, CardSub, Check, ErrorState, ErrorText, Field, Header, Loading, Note, Screen, notify } from '../../../ui/kit';
import { useFormScroll } from '../../../ui/keyboard';
import { space } from '../../../ui/tokens';

type Errors = Partial<Record<'realName' | 'nickname' | 'reason' | 'answers' | 'form', string>>;

/** S-33 가입 신청. 실명은 회원에 없을 때만 묻는다 (동아리 가입엔 실명이 필요) */
export default function Apply() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const refreshMe = useRefreshMe();
  const club = useClub(clubId);
  const apply = useApply(clubId);
  const [realName, setRealName] = useState('');
  const [nickname, setNickname] = useState('');
  const [reason, setReason] = useState('');
  const asked = useJoinQuestions(clubId, !!me.data);
  const [answers, setAnswers] = useState<Record<string, string>>({});
  const [agreed, setAgreed] = useState(false);
  const [done, setDone] = useState(false);
  const scroll = useFormScroll();
  const [errors, setErrors] = useState<Errors>({});

  if (me.isPending) return <Loading />;
  if (!me.data) return <ToLogin path={`/clubs/${clubId}/apply`} />;
  if (club.isPending) return <Loading />;
  // 신청할 수 있는 상태가 아니면 칸을 보이지 않고 맞는 화면으로. 방금 신청한 것은 아래에서 끝 화면을 보인다
  if (club.data && !done && !apply.isPending && !apply.isSuccess) {
    const status = club.data.myMembership?.status;
    if (status === 'ACTIVE') return <Redirect href={`/club?clubId=${clubId}`} />;
    if (status === 'PENDING') return <Redirect href={`/clubs/${clubId}/application`} />;
    if (!club.data.recruiting) return <Redirect href={`/clubs/${clubId}`} />;
  }
  if (asked.isPending) return <Loading />;
  // 무엇을 묻는지 모르면 신청을 받지 않는다. 질문을 모르는 앞 서버(정기 연습 칸이 함께 없다)에서는 묻지 않고 신청한다
  const unread = club.data ? (me.data && !asked.data && club.data.joinPolicy !== 'AUTO' && club.data.practiceTimes !== undefined ? asked : undefined) : club;
  if (unread) {
    return (
      <Screen>
        <Header title="가입 신청" />
        <ErrorState message={messageOf(unread.error)} onRetry={() => void unread.refetch()} />
      </Screen>
    );
  }
  const needsRealName = !me.data?.realName;
  // 바로 가입되는 동아리는 읽을 사람이 없어 서버가 가입 이유를 바로 지운다. 그래서 묻지 않는다
  // (강퇴됐던 사람만 승인을 거치며, 이때도 이유 없이 신청된다)
  const auto = club.data?.joinPolicy === 'AUTO';

  const questions = auto ? [] : (asked.data?.items ?? []);

  const answer = (id: string, value: string) => {
    setAnswers((a) => ({ ...a, [id]: value }));
    setErrors((e) => ({ ...e, answers: undefined }));
  };

  const submit = async () => {
    setErrors({});
    const missing = missingAnswers(questions, answers);
    if (missing.length) {
      setErrors({ answers: `답이 필요해요: ${missing.map((q) => q.label).join(', ')}` });
      return;
    }
    try {
      const result = await apply.mutateAsync({
        realName: needsRealName ? realName : undefined,
        nickname: nickname || undefined,
        reason: auto ? undefined : reason || undefined,
        // 질문이 없어도 보낸다: 빠지면 서버가 질문을 모르는 옛 앱으로 본다
        answers: answersOf(questions, answers),
        agreed: true,
      });
      if (needsRealName) {
        await refreshMe();
      }
      void askAfterAction();
      if (result.status === 'ACTIVE') {
        notify('가입됐어요', `${club.data?.name ?? '동아리'} 부원이 됐어요.`);
        router.dismissTo(`/club?clubId=${clubId}`);
      } else {
        setDone(true);
      }
    } catch (e) {
      if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        const shown = { realName: e.fieldError('realName'), nickname: e.fieldError('nickname'), reason: e.fieldError('reason'), answers: e.fieldError('answers') };
        setErrors(Object.values(shown).some(Boolean) ? shown : { form: messageOf(e) });
      } else if (e instanceof ApiError && e.code === 'REAL_NAME_REQUIRED') {
        setErrors({ realName: e.message });
      } else if (e instanceof ApiError && e.code === 'JOIN_QUESTIONS_CHANGED') {
        // 가입 방식이 함께 바뀌었을 수 있어 동아리도 다시 읽는다. 남은 질문의 답은 번호로 이어진다
        await Promise.all([asked.refetch(), club.refetch()]);
        setErrors({ answers: '그사이 질문이 바뀌었어요. 바뀐 질문을 확인해 주세요.' });
      } else {
        setErrors({ form: messageOf(e) });
      }
    }
  };

  if (done) {
    return (
      <Screen>
        <Finished
          icon="check"
          title="가입 신청이 접수됐어요"
          action={
            <>
              <Button label="가입 신청 현황 보기" onPress={() => router.replace(`/clubs/${clubId}/application`)} />
              <Button variant="plain" label="동아리 둘러보기" onPress={() => router.dismissTo('/clubs')} />
            </>
          }
        >
          운영진이 승인하면 알림으로 알려드릴게요.
        </Finished>
      </Screen>
    );
  }

  return (
    <Screen wide footer={<Button label={auto ? (agreed ? '바로 가입하기' : '동의 후 바로 가입하기') : agreed ? '가입 신청하기' : '동의 후 가입 신청하기'} onPress={submit} busy={apply.isPending} disabled={!agreed || (needsRealName && realName.trim().length === 0)} />}>
      <Header title={auto ? '바로 가입' : '가입 신청'} />
      <ScrollView {...scroll.scrollProps} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }} keyboardShouldPersistTaps="handled">
        {club.data ? <ClubRow name={club.data.name} photo={club.data.coverPhoto?.thumbUrl} sub={`${club.data.school?.name ?? REGIONS[club.data.region]}, 부원 ${club.data.memberCount}명`} {...recruitBadge(club.data)} /> : null}
        {auto ? <KeyValue label="가입 방식" value="승인 없이 바로 가입해요" /> : null}
        {needsRealName ? (
          <Field
            label="실명"
            value={realName}
            onChangeText={setRealName}
            error={errors.realName}
            hint="동아리 운영진과 부원 관리 권한자, 내가 신청한 행사의 주최자에게만 보여요. 회원 정보에 저장돼요."
            autoComplete="name"
            onFocus={scroll.onFocus}
          />
        ) : (
          <Field label="실명" value={me.data?.realName ?? ''} editable={false} />
        )}
        <Field
          label="동아리 닉네임 (선택)"
          value={nickname}
          onChangeText={setNickname}
          error={errors.nickname}
          maxLength={12}
          placeholder="비우면 내 닉네임을 써요"
          onFocus={scroll.onFocus}
        />
        {auto ? null : (
          <Field label="가입 이유 (선택)" value={reason} onChangeText={setReason} error={errors.reason} placeholder="운영진에게 하고 싶은 말" maxLength={100} onFocus={scroll.onFocus} />
        )}
        <AnswerFields questions={questions} answers={answers} onAnswer={answer} onFocus={scroll.onFocus} />
        <ErrorText>{errors.answers}</ErrorText>
        {/* 서버의 MembershipService.CONSENT_VERSION '2027-01'에 묶인 문구 (처리방침 3절과 같은 내용). 뜻이 바뀌면 판도 올린다 */}
        <Check label="개인정보 제공 동의 (필수)" checked={agreed} onToggle={() => setAgreed(!agreed)}>
          <CardSub>받는 사람: 이 동아리의 운영진과 부원 관리 권한자</CardSub>
          <CardSub>쓰는 곳: 가입 확인 · 부원 관리</CardSub>
          <CardSub>{`항목: 실명 · 닉네임 · 소개 · 프로필 사진${auto ? '' : ' · 가입 이유와 가입 질문의 답'}`}</CardSub>
          <CardSub>
            {auto
              ? '기간: 동아리를 나갈 때까지예요. 가입되지 않으면 신청이 끝날 때까지예요. 닉네임, 마지막 역할, 활동 기간은 나간 뒤에도 회원 탈퇴가 끝날 때까지 동아리 기록에 남아요.'
              : '기간: 가입 이유와 답은 신청이 처리될 때까지, 나머지는 동아리를 나갈 때까지예요. 가입되지 않으면 신청이 끝날 때까지예요. 닉네임, 마지막 역할, 활동 기간은 나간 뒤에도 회원 탈퇴가 끝날 때까지 동아리 기록에 남아요.'}
          </CardSub>
          <CardSub>동의하지 않을 수 있지만, 그러면 가입을 신청할 수 없어요.</CardSub>
          <View style={{ paddingTop: space.sm }}>
            <Note>{auto ? '신청하면 바로 활동할 수 있어요. 내보내진 적이 있으면 운영진이 승인한 뒤 활동할 수 있어요.' : '승인 후 활동할 수 있어요. 30일 안에 처리되지 않으면 저절로 취소돼요.'}</Note>
          </View>
        </Check>
        <ErrorText>{errors.form}</ErrorText>
      </ScrollView>
    </Screen>
  );
}

/** 로그인하면 이 화면으로 돌아온다 */
function ToLogin({ path }: { path: string }) {
  useEffect(() => rememberReturn(path), [path]);
  return <Redirect href="/login" />;
}
