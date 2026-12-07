package scene;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BackendApplication {

	public static void main(String[] args) {
		// 시각은 UTC로 다룬다. JDBC 드라이버가 연결할 때 JVM 시간대를 DB 세션 시간대로 보내므로
		// 연결 풀이 생기기 전에, 실행 방법(jar · Docker · systemd)과 상관없이 여기서 정한다
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
		SpringApplication.run(BackendApplication.class, args);
	}

}
