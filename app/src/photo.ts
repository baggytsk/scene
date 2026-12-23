import { File } from 'expo-file-system';
import * as ImageManipulator from 'expo-image-manipulator';
import * as ImagePicker from 'expo-image-picker';
import { authFetch } from './api/client';
import { ApiError, readProblem } from './api/errors';
import { isWeb } from './auth/tokens';
import { API_URL } from './config';

/** 사진 규칙: 앱이 긴 변 2048px 이하 jpg로 줄여 올린다 (서버가 다시 인코딩하고 EXIF를 지운다) */
const MAX_EDGE = 2048;

export type PickedPhoto = { uri: string };

/** 고른 그대로의 사진 (줄이기 전) */
export type RawPhoto = { uri: string; width: number; height: number };

export async function pickPhoto(): Promise<PickedPhoto | null> {
  const result = await ImagePicker.launchImageLibraryAsync({ mediaTypes: ['images'], quality: 1 });
  const asset = result.canceled ? null : result.assets[0];
  return asset ? shrink(asset) : null;
}

/** 여러 장. 고른 순서는 iOS 15+만 보장된다. 웹은 장수 제한이 없어 여기서 자른다. 줄이기는 올릴 때 한 장씩 */
export async function pickPhotos(limit: number): Promise<RawPhoto[]> {
  const result = await ImagePicker.launchImageLibraryAsync({
    mediaTypes: ['images'],
    quality: 1,
    allowsMultipleSelection: true,
    orderedSelection: true,
    selectionLimit: limit,
  });
  return result.canceled ? [] : result.assets.slice(0, limit).map(({ uri, width, height }) => ({ uri, width, height }));
}

export async function shrink(asset: RawPhoto): Promise<PickedPhoto> {
  const context = ImageManipulator.ImageManipulator.manipulate(asset.uri);
  const longest = Math.max(asset.width, asset.height);
  if (longest > MAX_EDGE) {
    context.resize(asset.width >= asset.height ? { width: MAX_EDGE } : { height: MAX_EDGE });
  }
  const image = await context.renderAsync();
  const saved = await image.saveAsync({ format: ImageManipulator.SaveFormat.JPEG, compress: 0.85 });
  return { uri: saved.uri };
}

type PhotoPurpose = 'USER_PROFILE' | 'CLUB_COVER' | 'EVENT' | 'MEMBER_PROFILE' | 'CLUB_POST' | 'CLUB_ITEM';

/** 올리고 사진 ID를 받는다. 붙이는 것은 그 기능의 API가 한다. 동아리 안에서만 보는 사진(MEMBER_PROFILE · CLUB_POST · CLUB_ITEM)은 clubId가 필요하다 */
export async function uploadPhoto(photo: PickedPhoto, purpose: PhotoPurpose, clubId?: string): Promise<string> {
  const form = new FormData();
  if (isWeb) {
    form.append('file', await (await fetch(photo.uri)).blob(), 'photo.jpg');
  } else {
    // 앱의 fetch(expo/fetch)는 { uri, name, type } 모양을 못 보내고 전송 전에 던진다. 파일은 File로 넣는다
    form.append('file', new File(photo.uri));
  }
  const response = await authFetch(
    new Request(`${API_URL}/photos?purpose=${purpose}${clubId ? `&clubId=${clubId}` : ''}`, {
      method: 'POST',
      body: form,
      credentials: isWeb ? 'include' : 'omit',
    }),
  );
  if (!response.ok) {
    throw new ApiError(await readProblem(response));
  }
  return (await response.json()).photoId;
}
