import { openLink } from '../event/codes';
import { Text } from '../ui/kit';
import { color, type } from '../ui/tokens';

/** 주소 끝에 붙은 문장 부호는 주소가 아니다 */
const LINK = /(https?:\/\/[^\s]*[^\s.,)\]'"])/;

/** 공지 본문. 주소를 누르면 연다 (서비스 관리자만 쓰는 글이라 링크를 그대로 믿는다) */
export function NoticeBody({ children }: { children: string }) {
  return (
    <Text selectable style={[type.prose, { color: color.text }]}>
      {children.split(LINK).map((part, i) =>
        i % 2 ? (
          <Text key={i} accessibilityRole="link" onPress={() => openLink(part)} style={[type.prose, { color: color.text, textDecorationLine: 'underline' }]}>
            {part}
          </Text>
        ) : (
          part
        ),
      )}
    </Text>
  );
}
