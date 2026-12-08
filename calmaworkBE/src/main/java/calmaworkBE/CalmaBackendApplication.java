package calmaworkBE;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

@SpringBootApplication
public class CalmaBackendApplication {

	public static void main(String[] args) {
		// Les créneaux sont saisis en heure de Tunis : le serveur (UTC sur Render) doit raisonner dans le même fuseau,
		// sinon check-in, disponibilités et rappels sont décalés d'une heure.
		TimeZone.setDefault(TimeZone.getTimeZone(System.getenv().getOrDefault("CALMA_TIMEZONE", "Africa/Tunis")));
		SpringApplication.run(CalmaBackendApplication.class, args);
	}

}
