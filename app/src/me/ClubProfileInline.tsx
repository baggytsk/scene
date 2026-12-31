import { useRef, useState } from 'react';
import { View } from 'react-native';
import { ApiError, messageOf } from '../api/errors';
import type { Me } from '../auth/session';
import { useClub, useUpdateMyClubProfile, type MyClub } from '../club/api';
import { ClubRow } from '../club/ClubRow';
import { roleOf } from '../club/members';
import { pickPhoto, uploadPhoto, type PickedPhoto } from '../photo';
import { PhotoCircle } from '../PhotoCircle';
import { Button, ChipGroup, ErrorText, Field, Note, Section } from '../ui/kit';
import { RetryLine } from '../ui/blocks';
import { space } from '../ui/tokens';

/**
 * 동아리 프로필 인라인 수정 (웹 프로필 수정 화면).
 * 동아리를 고르면 그 동아리에서 보이는 닉네임 · 소개 · 사진을 여기서 바로 고친다.
 * 저장 버튼은 기본 프로필과 따로다. 기수는 동아리 안 내 프로필 화면에서 고친다.
 */
export function ClubProfileInline({ clubs, me }: { clubs: MyClub[]; me: Me }) {
  const [clubId, setClubId] = useState(clubs[0]?.clubId);
  const club = clubs.find((c) => c.clubId === clubId) ?? clubs[0];
  if (!club) return null;
  return (
    <View style={{ gap: space.md }}>
      <Section title="동아리 프로필" />
      <Note>동아리마다 보이는 닉네임과 사진을 따로 정할 수 있어요.</Note>
      {clubs.length > 1 ? (
        <ChipGroup
          options={clubs.map((c) => ({ value: c.clubId, label: c.name }))}
          selected={[club.clubId]}
          onPick={setClubId}
        />
      ) : null}
      <ClubRow name={club.name} sub={[club.nickname && `닉네임 ${club.nickname}`, roleOf(club)].filter(Boolean).join(', ')} />
      {/* 동아리를 바꾸면 입력 상태를 새로 시작한다 */}
      <Editor key={club.clubId} clubId={club.clubId} me={me} />
    </View>
  );
}

/** 사진: 그대로 · 새로 고름 · 뺌 */
type Photo = { kind: 'keep' } | { kind: 'new'; photo: PickedPhoto } | { kind: 'none' };

function Editor({ clubId, me }: { clubId: string; me: Me }) {
  const club = useClub(clubId);
  const save = useUpdateMyClubProfile(clubId);
  const [typedNickname, setNickname] = useState<string>();
  const [typedBio, setBio] = useState<string>();
  const [photo, setPhoto] = useState<Photo>({ kind: 'keep' });
  /** 올렸는데 저장이 실패하면 다시 누를 때 또 올리지 않는다 */
  const uploaded = useRef<{ uri: string; photoId: string }>(undefined);
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState(false);
  const [errors, setErrors] = useState<{ nickname?: string; bio?: string; form?: string }>({});

  const my = club.data?.myMembership;
  const nickname = typedNickname ?? my?.nickname ?? '';
  const bio = typedBio ?? my?.bio ?? '';
  const dirty =
    (typedNickname !== undefined && typedNickname !== (my?.nickname ?? '')) ||
    (typedBio !== undefined && typedBio !== (my?.bio ?? '')) ||
    photo.kind !== 'keep';

  // 지금 값을 모르는 채로 저장하면 적어 둔 것이 지워진다
  if (club.isPending) return <Note>동아리 프로필을 불러오고 있어요.</Note>;
  if (!club.data || !my) return <RetryLine what="동아리 프로필을" onRetry={() => void club.refetch()} />;
  if (my.status && my.status !== 'ACTIVE') return <Note>부원으로 활동할 수 있게 된 뒤 동아리 프로필을 고칠 수 있어요.</Note>;

  const choosePhoto = async () => {
    try {
      const picked = await pickPhoto();
      if (picked) {
        setPhoto({ kind: 'new', photo: picked });
        setSaved(false);
      }
    } catch {
      setErrors({ form: '사진을 불러오지 못했어요.' });
    }
  };

  const submit = async () => {
    setBusy(true);
    setSaved(false);
    setErrors({});
    try {
      if (photo.kind === 'new' && uploaded.current?.uri !== photo.photo.uri) {
        uploaded.current = { uri: photo.photo.uri, photoId: await uploadPhoto(photo.photo, 'MEMBER_PROFILE', clubId) };
      }
      await save.mutateAsync({
        nickname: nickname.trim() || undefined,
        bio: bio.trim() || undefined,
        photoId: photo.kind === 'new' ? uploaded.current?.photoId : undefined,
        removePhoto: photo.kind === 'none' || undefined,
      });
      setPhoto({ kind: 'keep' });
      setNickname(undefined);
      setBio(undefined);
      setSaved(true);
    } catch (e) {
      if (e instanceof ApiError && e.code === 'VALIDATION_FAILED' && e.problem.errors?.length) {
        setErrors({ nickname: e.fieldError('nickname'), bio: e.fieldError('bio') });
      } else {
        setErrors({ form: messageOf(e) });
      }
    } finally {
      setBusy(false);
    }
  };

  const clubPhoto = photo.kind === 'new' ? photo.photo.uri : photo.kind === 'keep' ? my.profilePhotoThumbUrl : undefined;
  return (
    <View style={{ gap: space.lg }}>
      <PhotoCircle
        uri={clubPhoto ?? me.profilePhoto?.thumbUrl}
        name={nickname.trim() || me.nickname}
        label="동아리 사진 바꾸기"
        onPress={choosePhoto}
        removeLabel={photo.kind === 'new' ? '고른 사진 취소하기' : undefined}
        onRemove={
          photo.kind === 'new'
            ? () => setPhoto({ kind: 'keep' })
            : clubPhoto
              ? () => {
                  setPhoto({ kind: 'none' });
                  setSaved(false);
                }
              : undefined
        }
      />
      <Field
        label="동아리 닉네임"
        value={nickname}
        onChangeText={(v) => {
          setNickname(v);
          setSaved(false);
        }}
        error={errors.nickname}
        maxLength={12}
        placeholder={me.nickname}
        hint="예: 춤추는 하루"
      />
      <Field
        label="동아리 한 줄 소개"
        value={bio}
        onChangeText={(v) => {
          setBio(v);
          setSaved(false);
        }}
        error={errors.bio}
        maxLength={30}
        placeholder={me.bio}
      />
      <Note>이 동아리에서만 보여요. 비우면 내 프로필을 써요.</Note>
      <ErrorText>{errors.form}</ErrorText>
      {saved && !dirty ? <Note>동아리 프로필을 저장했어요.</Note> : null}
      <Button variant="secondary" label="동아리 프로필 저장하기" onPress={submit} busy={busy} disabled={!dirty} />
    </View>
  );
}
