import { router } from 'expo-router';
import { useState, type FormEvent } from 'react';
import { api } from '../api/client';
import { ApiError, apiError, messageOf } from '../api/errors';
import { useNicknameCheck } from '../auth/nicknameCheck';
import { takeReturn } from '../auth/returnTo';
import { signupDraft } from '../auth/signupDraft';
import { saveTokens } from '../auth/tokens';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../photo';
import { queryClient } from '../queryClient';
import { toast } from '../web/dialog';
import { Page } from '../web/Page';
import { Avatar } from '../web/parts';

type Errors = Partial<Record<'nickname' | 'realName' | 'bio' | 'form', string>>;

/** 웹 프로필 입력 (가입 2/3). 소셜 값으로 미리 채우지 않는다. 사진은 가입 직후 프로필에 붙인다 */
export default function Profile() {
  const [photo, setPhoto] = useState<PickedPhoto | null>(null);
  const [realName, setRealName] = useState('');
  const [withRealName, setWithRealName] = useState(false);
  const [nickname, setNickname] = useState('');
  const [bio, setBio] = useState('');
  const [errors, setErrors] = useState<Errors>({});
  const [busy, setBusy] = useState(false);
  const check = useNicknameCheck(nickname);
  const nicknameError = errors.nickname ?? check.error;

  const choosePhoto = async () => {
    try {
      const picked = await pickPhoto();
      if (picked) setPhoto(picked);
    } catch {
      setErrors({ form: '사진을 불러오지 못했어요.' });
    }
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setErrors({});
    try {
      const { data, error, response } = await api.POST('/auth/signup', {
        body: {
          signupToken: signupDraft.token() ?? undefined,
          agreements: signupDraft.agreements(),
          nickname,
          realName: realName || undefined,
          bio: bio || undefined,
          deadlineAlert: signupDraft.deadlineAlert(),
        },
      });
      if (!data) {
        handleError(apiError(error, response));
        return;
      }
      await saveTokens(data);
      signupDraft.clear();
      if (photo) await attachPhoto(photo, nickname, bio);
      void queryClient.resetQueries();
      router.replace((takeReturn(null) ?? '/signup/club') as '/home');
    } catch (err) {
      setErrors({ form: messageOf(err) });
    } finally {
      setBusy(false);
    }
  };

  const handleError = (error: ApiError) => {
    switch (error.code) {
      case 'NICKNAME_TAKEN':
        return setErrors({ nickname: error.message });
      case 'VALIDATION_FAILED':
        return setErrors({
          nickname: error.fieldError('nickname'),
          realName: error.fieldError('realName'),
          bio: error.fieldError('bio'),
          form: error.problem.errors?.length ? undefined : error.message,
        });
      case 'TERMS_NOT_AGREED':
        return router.replace('/signup/terms');
      case 'UNAUTHORIZED':
        return router.replace({ pathname: '/login', params: { error: 'SIGNUP_EXPIRED' } });
      case 'ALREADY_SIGNED_UP':
        return router.replace({ pathname: '/login', params: { error: 'ALREADY_SIGNED_UP' } });
      default:
        return setErrors({ form: error.message });
    }
  };

  return (
    <Page title="프로필 입력">
      <form className="form-col" onSubmit={(e) => void submit(e)} noValidate>
        <div className="auth-steps">
          <span>프로필 입력</span>
          <span>2 / 3</span>
        </div>
        <div className="page-head">
          <h1>어떻게 부를까요?</h1>
        </div>
        <div className="photo-pick">
          <Avatar url={photo?.uri} name={nickname || 'S'} />
          <button className="secondary" type="button" onClick={() => void choosePhoto()}>
            {photo ? '사진 바꾸기' : '사진 고르기'}
          </button>
        </div>
        <label className="field">
          <span>닉네임</span>
          <input
            className="input"
            value={nickname}
            placeholder="2~12자"
            maxLength={12}
            autoComplete="nickname"
            aria-invalid={nicknameError ? true : undefined}
            aria-describedby={nicknameError ? 'signup-nickname-error' : check.hint ? 'signup-nickname-hint' : undefined}
            onChange={(e) => {
              setNickname(e.target.value);
              setErrors((prev) => ({ ...prev, nickname: undefined }));
            }}
          />
          {nicknameError ? (
            <p className="err" id="signup-nickname-error" role="alert">{nicknameError}</p>
          ) : check.hint ? (
            <p className="hint" id="signup-nickname-hint">{check.hint}</p>
          ) : null}
        </label>
        <label className="field">
          <span>한 줄 소개 (선택)</span>
          <input
            className="input"
            value={bio}
            placeholder="30자까지"
            maxLength={30}
            aria-invalid={errors.bio ? true : undefined}
            onChange={(e) => setBio(e.target.value)}
          />
          {errors.bio ? <p className="err" role="alert">{errors.bio}</p> : null}
        </label>
        {withRealName ? (
          <>
            <label className="field">
              <span>실명 (선택)</span>
              <input
                className="input"
                value={realName}
                autoComplete="name"
                autoFocus
                aria-invalid={errors.realName ? true : undefined}
                onChange={(e) => setRealName(e.target.value)}
              />
              {errors.realName ? (
                <p className="err" role="alert">{errors.realName}</p>
              ) : (
                <p className="hint">동아리 운영진과 내가 신청한 행사의 주최자에게만 보여요. 한 번만 고칠 수 있어요.</p>
              )}
            </label>
            <button
              className="textbtn"
              type="button"
              onClick={() => {
                setWithRealName(false);
                setRealName('');
                setErrors((prev) => ({ ...prev, realName: undefined }));
              }}
            >
              실명 적지 않기
            </button>
          </>
        ) : (
          <button className="textbtn" type="button" onClick={() => setWithRealName(true)}>
            실명 추가하기
          </button>
        )}
        {errors.form ? <p className="err" role="alert">{errors.form}</p> : null}
        <div className="actions">
          <button className="primary wide" type="submit" disabled={busy || nickname.trim().length < 2 || check.checking || !!nicknameError}>
            다음
          </button>
        </div>
      </form>
    </Page>
  );
}

/** 가입은 끝났으니 사진이 실패해도 홈으로 간다 */
async function attachPhoto(photo: PickedPhoto, nickname: string, bio: string) {
  try {
    const photoId = await uploadPhoto(photo, 'USER_PROFILE');
    const { response } = await api.PUT('/me/profile', { body: { nickname, bio: bio || undefined, photoId } });
    if (!response.ok) throw new Error();
  } catch {
    toast('가입했어요. 사진은 올리지 못했어요. 사진 없이 시작할게요.');
  }
}
