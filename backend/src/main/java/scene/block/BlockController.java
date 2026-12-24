package scene.block;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.SceneAuthentication;

/** 내 차단 목록 (FN-7) */
@RestController
class BlockController {

    private final UserBlocks blocks;

    BlockController(UserBlocks blocks) {
        this.blocks = blocks;
    }

    @GetMapping("/me/blocks")
    UserBlocks.BlockedUsers blocks(SceneAuthentication user) {
        return blocks.list(user.userId());
    }

    @PutMapping("/me/blocks/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void block(SceneAuthentication user, @PathVariable UUID userId) {
        blocks.block(user.userId(), userId);
    }

    @DeleteMapping("/me/blocks/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unblock(SceneAuthentication user, @PathVariable UUID userId) {
        blocks.unblock(user.userId(), userId);
    }
}
