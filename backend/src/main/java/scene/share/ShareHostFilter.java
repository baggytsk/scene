package scene.share;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;
import scene.common.web.ShareLinks;

/**
 * 공유 호스트(운영 link.thescene.co.kr)로 온 요청은 공유 페이지 · 앱 링크 확인 파일만 받고 나머지는 404.
 * API · 로그인이 영구 공유 도메인으로 새지 않게 한다. 앞단은 Host를 원래 값대로 넘겨야 한다 (리허설 때 curl로 확인).
 */
final class ShareHostFilter extends OncePerRequestFilter {

    private final String shareHost;

    ShareHostFilter(String shareHost) {
        this.shareHost = shareHost;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (shareHost.equalsIgnoreCase(request.getServerName()) && !sharePath(request)) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean sharePath(HttpServletRequest request) {
        String method = request.getMethod();
        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            return false;
        }
        String path = request.getRequestURI();
        return path.startsWith(ShareLinks.EVENT_PATH) || path.startsWith(ShareLinks.CLUB_PATH)
                || path.equals("/.well-known/apple-app-site-association")
                || path.equals("/.well-known/assetlinks.json");
    }
}
