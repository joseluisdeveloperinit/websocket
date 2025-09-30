package websocket.client;


import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

public class ClientePersistente {
	private static final String APP_NAME = "ServidorWebPersistente";
	private static final String CONFIG_DIR = System.getProperty("user.home") + "/." + APP_NAME + "/";
	private static final String LOG_FILE = CONFIG_DIR + "registro.log";
	private static final String URL_FILE = CONFIG_DIR + "ultima_url.txt";

	private static ScheduledExecutorService scheduler;
	private static Process serveoProcess;
	private static WebSocketClient clienteWebSocket;
	private static String serveoUrlActual = null;
	private static String ultimaUrlEnviada = null;

	// Configuración
	private static final int PUERTO_WEB = 2080;
	private static final String URL_WEBSOCKET = "ws://localhost:8080";
	private static final int INTERVALO_VERIFICACION = 30;

	public static void main(String[] args) {
		mostrarBanner();
		crearDirectorioConfig();
		cargarUltimaUrl();
		logInicio();

		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			log("🔴 Aplicación detenida por el usuario");
			limpiarRecursos();
		}));

		iniciarSupervision();
		mantenerInterfazUsuario();
	}

	// === MÉTODOS DE WEBSOCKET ===
	private static boolean conectarWebSocket() {
		try {
			URI serverUri = new URI(URL_WEBSOCKET);

			clienteWebSocket = new WebSocketClient(serverUri) {
				@Override
				public void onOpen(ServerHandshake handshake) {
					System.out.println("✅ Conectado al servidor WebSocket");
					log("🔗 WebSocket conectado");
					// Reenviar URL si existe
					if (serveoUrlActual != null) {
						enviarUrlAlServidor(serveoUrlActual);
					}
				}

				@Override
				public void onMessage(String message) {
					System.out.println("📥 Servidor: " + message);
				}

				@Override
				public void onClose(int code, String reason, boolean remote) {
					System.out.println("❌ WebSocket cerrado: " + reason);
				}

				@Override
				public void onError(Exception ex) {
					log("❌ Error WebSocket: " + ex.getMessage());
				}
			};

			CompletableFuture<Boolean> conexionFuture = CompletableFuture.supplyAsync(() -> {
				try {
					clienteWebSocket.connect();
					int intentos = 0;
					while (!clienteWebSocket.isOpen() && intentos < 30) {
						Thread.sleep(100);
						intentos++;
					}
					return clienteWebSocket.isOpen();
				} catch (Exception e) {
					return false;
				}
			});

			return conexionFuture.get(10, TimeUnit.SECONDS);

		} catch (Exception e) {
			log("❌ Error conectando WebSocket: " + e.getMessage());
			return false;
		}
	}

	// 🕐 Verificar si el servidor confirmó la URL
	private static boolean estaUrlConfirmadaEnServidor() {
		// Podrías implementar un sistema de ACK del servidor
		// Por ahora asumimos que si se envió recientemente, está confirmada
		try {
			if (Files.exists(Paths.get(URL_FILE))) {
				long lastModified = Files.getLastModifiedTime(Paths.get(URL_FILE)).toMillis();
				long now = System.currentTimeMillis();
				return (now - lastModified) < (5 * 60 * 1000); // 5 minutos
			}
		} catch (Exception e) {
			// Ignorar
		}
		return false;
	}

	private static void programarVerificacionConfirmacion() {
		// Verificar en 30 segundos si necesitamos reenviar
		CompletableFuture.delayedExecutor(30, TimeUnit.SECONDS).execute(() -> {
			if (!estaUrlConfirmadaEnServidor() && serveoUrlActual != null) {
				System.out.println("🔄 Reenviando URL (sin confirmación)...");
				enviarUrlAlServidor(serveoUrlActual);
			}
		});
	}

	private static void enviarUrlAlServidor(String serveoUrl) {
		if (clienteWebSocket != null && clienteWebSocket.isOpen()) {

			// 🎯 LÓGICA MEJORADA DE ENVÍO
			boolean deberiaEnviar = false;

			if (ultimaUrlEnviada == null) {
				// Primera vez
				deberiaEnviar = true;
				System.out.println("📤 Enviando URL inicial...");
			} else if (!serveoUrl.equals(ultimaUrlEnviada)) {
				// URL cambió
				deberiaEnviar = true;
				System.out.println("📤 Enviando NUEVA URL...");
			} else if (!estaUrlConfirmadaEnServidor()) {
				// Misma URL pero servidor podría necesitarla de nuevo
				deberiaEnviar = true;
				System.out.println("📤 Reenviando URL (sin confirmación)...");
			}

			if (deberiaEnviar) {
				String mensaje = "SERVEO_URL:" + serveoUrl;
				clienteWebSocket.send(mensaje);
				System.out.println("📤 URL enviada al servidor: " + serveoUrl);
				log("📤 URL enviada: " + serveoUrl);
				guardarUltimaUrl(serveoUrl);

				// Programar verificación de confirmación
				programarVerificacionConfirmacion();
			} else {
				System.out.println("ℹ️  URL sin cambios, no se reenvía");
			}
		} else {
			System.out.println("⚠️  WebSocket no conectado, URL pendiente: " + serveoUrl);
			// La URL se enviará cuando WebSocket se reconecte (en onOpen)
		}
	}

	// === MÉTODOS DE SERVEO ===
	private static String iniciarServeo() {
		try {
			System.out.println("🚀 Iniciando Serveo...");

			ProcessBuilder pb = new ProcessBuilder("ssh", "-o", "StrictHostKeyChecking=no", "-R",
					"80:localhost:" + PUERTO_WEB, "serveo.net");
			pb.redirectErrorStream(true);
			serveoProcess = pb.start();

			CompletableFuture<String> urlFuture = CompletableFuture.supplyAsync(() -> {
				try (BufferedReader reader = new BufferedReader(
						new InputStreamReader(serveoProcess.getInputStream()))) {

					String line;
					while ((line = reader.readLine()) != null) {
						System.out.println("Serveo: " + line);
						String url = extraerUrlServeo(line);
						if (url != null) {
							System.out.println("✅ URL detectada: " + url);
							return url;
						}
					}
				} catch (Exception e) {
					log("❌ Error leyendo Serveo: " + e.getMessage());
				}
				return null;
			});

			String url = urlFuture.get(15, TimeUnit.SECONDS);
			if (url != null && esperarServeoListo(url)) {
				return url;
			}
			return null;

		} catch (Exception e) {
			log("❌ Error iniciando Serveo: " + e.getMessage());
			return null;
		}
	}

	private static String extraerUrlServeo(String line) {
		if (line.contains("https://")) {
			int start = line.indexOf("https://");
			String sub = line.substring(start);
			int end = sub.indexOf(" ");
			if (end == -1)
				end = sub.length();
			return sub.substring(0, end).trim();
		}
		return null;
	}

	private static boolean esperarServeoListo(String url) {
		try {
			System.out.println("⏳ Verificando Serveo...");
			for (int i = 0; i < 10; i++) {
				try {
					java.net.URL serveoUrl = new java.net.URL(url);
					java.net.HttpURLConnection conn = (java.net.HttpURLConnection) serveoUrl.openConnection();
					conn.setConnectTimeout(5000);
					conn.setRequestMethod("GET");
					int responseCode = conn.getResponseCode();
					System.out.println("✅ Serveo responde: " + responseCode);
					return true;
				} catch (java.net.ConnectException e) {
					System.out.println("⌛ Reintento " + (i + 1) + "/10");
					Thread.sleep(2000);
				}
			}
			return false;
		} catch (Exception e) {
			return false;
		}
	}

	// === MÉTODOS DE PERSISTENCIA ===
	private static void cargarUltimaUrl() {
		try {
			if (Files.exists(Paths.get(URL_FILE))) {
				ultimaUrlEnviada = new String(Files.readAllBytes(Paths.get(URL_FILE))).trim();
				System.out.println("📁 Última URL: " + ultimaUrlEnviada);
			}
		} catch (IOException e) {
			// No problem
		}
	}

	private static void guardarUltimaUrl(String url) {
		try {
			Files.write(Paths.get(URL_FILE), url.getBytes());
			ultimaUrlEnviada = url;
		} catch (IOException e) {
			log("❌ Error guardando URL");
		}
	}

	// === MÉTODOS DE SUPERVISIÓN ===
	private static void iniciarSupervision() {
		scheduler = Executors.newScheduledThreadPool(1);

		// Conectar WebSocket inmediatamente
		conectarWebSocket();

		scheduler.scheduleAtFixedRate(() -> {
			try {
				verificarYServicios();
			} catch (Exception e) {
				log("❌ Error en supervisión: " + e.getMessage());
			}
		}, 0, INTERVALO_VERIFICACION, TimeUnit.SECONDS);

		System.out.println("✅ Supervisión iniciada (cada " + INTERVALO_VERIFICACION + "s)");
	}

	private static void verificarYServicios() {
		// Servidor web
		if (!estaServidorWebActivo()) {
			log("🌐 Iniciando servidor web...");
			WebServer.startWebServer();
		}

		// WebSocket
		if (clienteWebSocket == null || !clienteWebSocket.isOpen()) {
			log("🔗 Reconectando WebSocket...");
			conectarWebSocket();
		}

		// Serveo
		gestionarServeo();

		mostrarEstadoConsola();
	}

	private static boolean estaServidorWebActivo() {
		try {
			java.net.URL url = new java.net.URL("http://localhost:" + PUERTO_WEB);
			java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
			conn.setConnectTimeout(3000);
			int responseCode = conn.getResponseCode();
			return true;
		} catch (Exception e) {
			return false;
		}
	}

	private static void gestionarServeo() {
		try {
			if (serveoProcess == null || !serveoProcess.isAlive()) {
				log("🚀 Iniciando Serveo...");
				String nuevaUrl = iniciarServeo();

				if (nuevaUrl != null) {
					// 🔍 DETECTAR SI LA URL REALMENTE CAMBIÓ
					boolean urlCambio = !nuevaUrl.equals(serveoUrlActual);

					serveoUrlActual = nuevaUrl;
					log("✅ Serveo iniciado: " + nuevaUrl);

					if (urlCambio) {
						System.out.println("🔄 URL CAMBIÓ: " + nuevaUrl);
						log("🔄 Nueva URL detectada: " + nuevaUrl);
					} else {
						System.out.println("ℹ️  URL se mantiene: " + nuevaUrl);
					}

					System.out.println("🌐 URL Pública: " + nuevaUrl);

					// 📤 ENVIAR SIEMPRE (por si el servidor se reinició)
					// pero con lógica inteligente
					enviarUrlAlServidor(nuevaUrl);
				}
			} else {
				// Serveo está corriendo, verificar si sigue funcionando
				verificarServeoActivo();
			}
		} catch (Exception e) {
			log("❌ Error en Serveo: " + e.getMessage());
		}
	}

	private static void verificarServeoActivo() {
		if (serveoUrlActual != null) {
			try {
				java.net.URL url = new java.net.URL(serveoUrlActual);
				java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
				conn.setConnectTimeout(5000);
				conn.setRequestMethod("GET");
				int responseCode = conn.getResponseCode();

				if (responseCode != 200) {
					log("⚠️  Serveo responde con error: " + responseCode);
					// Considerar reinicio si hay problemas persistentes
				}
			} catch (Exception e) {
				log("❌ Serveo no responde: " + e.getMessage());
				// Serveo murió, forzar reinicio
				if (serveoProcess != null) {
					serveoProcess.destroy();
				}
			}
		}
	}

	// === MÉTODOS DE INTERFAZ ===
	private static void mostrarBanner() {
		System.out.println("=".repeat(50));
		System.out.println("🌐 " + APP_NAME + " COMPLETO");
		System.out.println("=".repeat(50));
		System.out.println("Servidor web + Serveo + WebSocket + Persistencia");
		System.out.println("📊 Logs: " + CONFIG_DIR + "registro.log");
		System.out.println("🛑 Detener: Ctrl + C");
		System.out.println("=".repeat(50));
		System.out.println();
	}

	private static void crearDirectorioConfig() {
		try {
			Files.createDirectories(Paths.get(CONFIG_DIR));
		} catch (IOException e) {
			System.err.println("❌ Error creando directorio: " + e.getMessage());
		}
	}

	private static void mostrarEstadoConsola() {
		String timestamp = new SimpleDateFormat("HH:mm:ss").format(new Date());
		String web = estaServidorWebActivo() ? "✅" : "❌";
		String serveo = (serveoProcess != null && serveoProcess.isAlive()) ? "✅" : "❌";
		String ws = (clienteWebSocket != null && clienteWebSocket.isOpen()) ? "✅" : "❌";

		System.out.println("[" + timestamp + "] Web:" + web + " Serveo:" + serveo + " WS:" + ws);
	}

	private static void mantenerInterfazUsuario() {
		try {
			System.out.println("\n💡 Enter para opciones | Ctrl+C para salir\n");
			BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
			while (true) {
				if (reader.ready()) {
					reader.readLine();
					mostrarMenuOpciones();
				}
				Thread.sleep(1000);
			}
		} catch (Exception e) {
			// Silencio
		}
	}

	private static void mostrarMenuOpciones() {
		System.out.println("\n=== OPCIONES ===");
		System.out.println("1 - Ver URL pública");
		System.out.println("2 - Ver log");
		System.out.println("3 - Estado completo");
		System.out.println("4 - Reiniciar Serveo");
		System.out.println("5 - Salir");
		System.out.print("Opción: ");

		try {
			BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
			String opcion = reader.readLine();

			switch (opcion) {
			case "1":
				System.out.println("🌐 URL: " + (serveoUrlActual != null ? serveoUrlActual : "No disponible"));
				break;
			case "2":
				mostrarLog();
				break;
			case "3":
				mostrarEstadoCompleto();
				break;
			case "4":
				reiniciarServeo();
				break;
			case "5":
				System.exit(0);
				break;
			default:
				System.out.println("❌ Opción inválida");
			}
		} catch (IOException e) {
			System.out.println("❌ Error leyendo entrada");
		}
	}

	private static void reiniciarServeo() {
		System.out.println("🔄 Reiniciando Serveo...");
		if (serveoProcess != null)
			serveoProcess.destroy();
		serveoUrlActual = null;
	}

	private static void mostrarLog() {
		try {
			if (Files.exists(Paths.get(LOG_FILE))) {
				System.out.println("\n=== ÚLTIMOS LOGS ===");
				Files.lines(Paths.get(LOG_FILE)).skip(Math.max(0, Files.lines(Paths.get(LOG_FILE)).count() - 10))
						.forEach(System.out::println);
			}
		} catch (IOException e) {
			System.out.println("❌ Error leyendo log");
		}
	}

	private static void mostrarEstadoCompleto() {
		System.out.println("\n=== ESTADO COMPLETO ===");
		System.out.println("🌐 Web: " + (estaServidorWebActivo() ? "✅" : "❌"));
		System.out.println("🔗 Serveo: " + ((serveoProcess != null && serveoProcess.isAlive()) ? "✅" : "❌"));
		System.out.println("📡 WebSocket: " + ((clienteWebSocket != null && clienteWebSocket.isOpen()) ? "✅" : "❌"));
		if (serveoUrlActual != null) {
			System.out.println("🌐 URL: " + serveoUrlActual);
			System.out.println("📤 Enviada: " + (serveoUrlActual.equals(ultimaUrlEnviada) ? "✅" : "❌"));
		}
	}

	private static void log(String mensaje) {
		try {
			String logEntry = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()) + " - " + mensaje + "\n";
			Files.write(Paths.get(LOG_FILE), logEntry.getBytes(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			System.err.println("❌ Error en log");
		}
	}

	private static void logInicio() {
		log("🟢 INICIO - Usuario: " + System.getProperty("user.name"));
	}

	private static void limpiarRecursos() {
		try {
			if (scheduler != null)
				scheduler.shutdown();
			if (serveoProcess != null)
				serveoProcess.destroy();
			if (clienteWebSocket != null)
				clienteWebSocket.close();
			WebServer.stopWebServer();
			log("🔴 APLICACIÓN DETENIDA");
			System.out.println("👋 " + APP_NAME + " detenido");
		} catch (Exception e) {
			System.err.println("Error en limpieza");
		}
	}
}