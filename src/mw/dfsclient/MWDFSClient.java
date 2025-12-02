package mw.dfsclient;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.ws.rs.ProcessingException;
import javax.ws.rs.WebApplicationException;
import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.GenericType;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

public class MWDFSClient {
	// JAX-RS HTTP Client to reach namenode specified at command line
	private final WebTarget namenode;

	private static final int BLOCK_SIZE = 1 << 20;

	public MWDFSClient(String namenode_str) {
		Client client = ClientBuilder.newClient();
		namenode = client.target("http://" + namenode_str + "/namenode");
	}

	// 
	private static class BlockLocation {
		public String blockId;
		public String host;
		public int port;
	}

	private static class FileMetaData {
		public String fileName;
		public long fileSize;
		public List<BlockLocation> blocks;
	}


	// ##############################
	// # LOW-LEVEL PROTOCOL HELPERS #
	// ##############################

	private void uploadBlock(String host, int port, String blockId, byte[] data) throws MWWebServiceException {
		
		if (data == null) {
			throw new MWWebServiceException("UploadBlock: Daten-Array ist null.");
		}
		if (data.length > BLOCK_SIZE) {
			throw new MWWebServiceException("UploadBlock: Blockgröße überschreitet 1 MiB ("+ data.length + " Bytes).");		
		}
		
		try {
			Client client = ClientBuilder.newClient();
			WebTarget target = client.target("http://" + host + ":" + port)
									 .path("datablock")
									 .path(blockId);

			Response resp = target.request().put(Entity.entity(data, "application/octet-stream"));

			int status = resp.getStatus();
			if (status != 200 && status != 201 && status != 204) {
				if (status == 400) {
					throw new MWWebServiceException("Datanode lehnt Block-ID ab (400 Bad Request)."
					+"Ungültiger Blockname: " + blockId);
				}
				if (status == 413) {
					throw new MWWebServiceException("Datanode meldet: Block zu groß (413 Request Entity Too Large).");
				}
				throw new MWWebServiceException("Unerwarteter Status beim UploadBlock: " + status);
			}	
			
		} catch (WebApplicationException wae) {
			throw new MWWebServiceException("PUT Block fehlgeschlagen: "
					+ wae.getResponse().getStatus() + " " + wae.getMessage());
		} catch (Exception e) {
			throw new MWWebServiceException("Fehler beim Upload des Blocks: " + e.getMessage());
		}
	}

	private byte[] downloadBlock(String host, int port, String blockId) throws MWWebServiceException {
		try {
			Client client = ClientBuilder.newClient();
			WebTarget target = client.target("http://" + host + ":" + port)
									 .path("datablock")
									 .path(blockId);
			Response resp = target.request("application/octet-stream").get();

			int status = resp.getStatus();
			if (status != 200) {
				if (status == 404) {
					throw new MWWebServiceException("Block nicht gefunden auf Datanode: " + blockId);
				}
				throw new MWWebServiceException("Unerwarteter Status beim DownloadBlock: " + status);
			}

			return resp.readEntity(byte[].class);
		
		} catch (WebApplicationException wae) {
			throw new MWWebServiceException("GET Block fehlgeschlagen: "
					+ wae.getResponse().getStatus() + " " + wae.getMessage());
		} catch (Exception e) {
			throw new MWWebServiceException("Fehler beim Download des Blocks: " + e.getMessage());
		}
	}


	// ###########################
	// # COMMAND IMPLEMENTATIONS #
	// ###########################

	private void listFiles() throws MWWebServiceException {
		try {
			Map<String, Long> files = namenode
					.request(MediaType.APPLICATION_JSON_TYPE)
					.get(new GenericType<Map<String, Long>>() {});

			if (files == null || files.isEmpty()) {
				System.out.println("Keine Dateien vorhanden.");
				return;
			}
			Map<String, Long> sorted = new TreeMap<>(files);

			for (Map.Entry<String, Long> entry : sorted.entrySet()) {
				String name = entry.getKey();
				Long size = entry.getValue();
				if (size == null) size = 0L;

				System.out.println(name + "  (" + size + " bytes)");
			}

		} catch (WebApplicationException wae) {
			throw new MWWebServiceException("HTTP-Fehler beim Abrufen der Dateiliste: "
					+ wae.getResponse().getStatus() + " " + wae.getMessage());
		} catch (ProcessingException pe) {
			throw new MWWebServiceException("Verbindungsfehler zum Namenode: " + pe.getMessage());
		}
	}

	private void uploadFile(String path, int replicas) throws MWWebServiceException {
		File file = new File(path);
		if (!file.exists() || !file.isFile()) {
			throw new MWWebServiceException("UploadFile: Datei existiert nicht oder ist keine reguläre Datei: " + path);
		}

		String fileName = file.getName();
		System.out.println("Uploading '" + path + "' als '" + fileName + "' (" + file.length() + " Bytes)…");

		String lease = null;
		long totalSize = 0L;

		try {
			Response lockResp = namenode
					.path(fileName)
					.path("lock")
					.request(MediaType.TEXT_PLAIN_TYPE)
					.post(Entity.text(""));

			if (lockResp.getStatus() != 200) {
				throw new MWWebServiceException("Lease konnte nicht geholt werden, Status: " + lockResp.getStatus());
			}
			lease = lockResp.readEntity(String.class);

			try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(file))) {
				byte[] buffer = new byte[BLOCK_SIZE];

				while (true) {
					int read = 0;
					while (read < BLOCK_SIZE) {
						int r = in.read(buffer, read, BLOCK_SIZE - read);
						if (r == -1) break;
						read += r;
					}

					if (read <= 0) {
						break;
					}

					// Letzten Block auf exakte Länge kürzen
					byte[] blockData;
					if (read == BLOCK_SIZE) {
						blockData = buffer;
					} else {
						blockData = Arrays.copyOf(buffer, read);
					}

					//Block vom Namenode allozieren
					BlockLocation loc = namenode
							.path(fileName)
							.path("alloc")
							.request(MediaType.APPLICATION_JSON_TYPE)
							.post(Entity.text(""), BlockLocation.class);

					uploadBlock(loc.host, loc.port, loc.blockId, blockData);

					totalSize += read;

					Response commitResp = namenode
							.path(fileName)
							.path("commit")
							.queryParam("lease", lease)
							.queryParam("size", totalSize)
							.queryParam("blockId", loc.blockId)
							.queryParam("host", loc.host)
							.queryParam("port", loc.port)
							.request(MediaType.APPLICATION_JSON_TYPE)
							.post(Entity.text(""));

					if (commitResp.getStatus() != 200) {
						throw new MWWebServiceException(
								"Commit fehlgeschlagen für Block " + loc.blockId + ", Status: " + commitResp.getStatus());
					}
				}
			}

			System.out.println("Upload abgeschlossen: " + fileName + " (" + totalSize + " Bytes).");

		} catch (IOException ioe) {
			throw new MWWebServiceException("Fehler beim Lesen der Datei '" + path + "': " + ioe.getMessage());
		} catch (ProcessingException | WebApplicationException we) {
			throw new MWWebServiceException("HTTP/Client-Fehler beim Upload: " + we.getMessage());
		} finally {
			if (lease != null) {
				try {
					namenode
							.path(fileName)
							.path("unlock")
							.queryParam("lease", lease)
							.request()
							.post(Entity.text(""));
				} catch (Exception ignore) {
				}
			}
		}
	}

	private void downloadFile(String path) throws MWWebServiceException {

		String fileName = path;

		FileMetaData meta;
		try {
			meta = namenode
					.path(fileName)
					.request(MediaType.APPLICATION_JSON_TYPE)
					.get(FileMetaData.class);
		} catch (WebApplicationException wae) {
			int status = wae.getResponse().getStatus();
			if (status == 404) {
				throw new MWWebServiceException("DownloadFile: Datei im DFS nicht gefunden: " + fileName);
			}
			throw new MWWebServiceException("HTTP-Fehler beim Abrufen der Metadaten: "
					+ status + " " + wae.getMessage());
		} catch (ProcessingException pe) {
			throw new MWWebServiceException("Verbindungsfehler zum Namenode beim Download: " + pe.getMessage());
		}

		if (meta == null || meta.blocks == null || meta.blocks.isEmpty()) {
			throw new MWWebServiceException("DownloadFile: Keine Blöcke für Datei " + fileName + " vorhanden.");
		}
		File outFile = new File(fileName);
		System.out.println("Lade Datei '" + fileName + "' herunter ("
				+ meta.fileSize + " Bytes, " + meta.blocks.size() + " Blöcke)...");

		long remaining = meta.fileSize;

		try (FileOutputStream fos = new FileOutputStream(outFile)) {

			for (BlockLocation loc : meta.blocks) {
				if (remaining <= 0) break; 

				byte[] blockData = downloadBlock(loc.host, loc.port, loc.blockId);
				if (blockData == null || blockData.length == 0) {
					throw new MWWebServiceException("DownloadFile: Leerer Block empfangen: " + loc.blockId);
				}

				// Nur so viele Bytes schreiben, wie laut fileSize noch fehlen
				int toWrite;
				if (remaining >= blockData.length) {
					toWrite = blockData.length;
				} else {
					toWrite = (int) remaining;
				}

				fos.write(blockData, 0, toWrite);
				remaining -= toWrite;
			}

			
			if (remaining != 0) {
				System.err.println("WARNUNG: DownloadFile: Es fehlen noch " + remaining
						+ " Bytes gegenüber der erwarteten Dateigröße.");
			}

			System.out.println("Download abgeschlossen: " + outFile.getName());

		} catch (IOException ioe) {
			throw new MWWebServiceException("Fehler beim Schreiben der lokalen Datei '"
					+ outFile.getName() + "': " + ioe.getMessage());
		}
	}

	private void removeFile(String path) throws MWWebServiceException {
		String fileName = path;

		try {
			Response resp = namenode
					.path(fileName)
					.request()
					.delete();

			int status = resp.getStatus();

			if (status == 200 || status == 204) {
				System.out.println("Datei '" + fileName + "' wurde aus dem DFS gelöscht.");
				return;
			}

			if (status == 404) {
				throw new MWWebServiceException("RemoveFile: Datei im DFS nicht gefunden: " + fileName);
			}

			if (status == 409) {
				throw new MWWebServiceException(
						"RemoveFile: Datei '" + fileName + "' ist aktuell durch ein Lease gesperrt; Löschen nicht erlaubt.");
			}

			throw new MWWebServiceException("RemoveFile: Unerwarteter HTTP-Status vom Namenode: " + status);

		} catch (ProcessingException pe) {
			throw new MWWebServiceException(
					"RemoveFile: Verbindungsfehler zum Namenode: " + pe.getMessage());
		}
	}


	// #########
	// # SHELL #
	// #########

	public void shell() {
		// Create input reader and process commands
		BufferedReader commandLine = new BufferedReader(new InputStreamReader(System.in));
		while(true) {
			// Print prompt
			System.out.print("[DFS]> ");
			System.out.flush();

			// Read next line
			String command;
			try {
				command = commandLine.readLine();
			} catch(IOException ioe) {
				break;
			}
			if(command == null) break;
			if(command.isEmpty()) continue;

			// Prepare command
			String[] args = splitUnescapeArgs(command);
			if(args.length == 0) continue;
			args[0] = args[0].toLowerCase();

			try {
				// Process command
				boolean loop = processCommand(args);
				if(!loop) break;
			} catch(IllegalArgumentException iae) {
				System.err.println(iae.getMessage());
			} catch(MWWebServiceException wse) {
				System.err.println("Web service error: " + wse.getMessage());
			}
		}

		// Close input reader
		try {
			commandLine.close();
		} catch(IOException ioe) {
			// Ignore
		}
	}

	// Internal function for argument parsing. Do not use.
	private static String[] splitUnescapeArgs(String x) {
		boolean quoted = false, escaping = false;
		LinkedList<String> result = new LinkedList<>();
		StringBuilder sb = new StringBuilder();

		for (int i = 0; i < x.length(); i++) {
			Character c = x.charAt(i);

			if (escaping) {
				escaping = false;
				sb.append(c);
				continue;
			}

			if (c == '\\') { escaping = true; continue; }
			if (c == '"')  { quoted = ! quoted; continue; }
			if (Character.isWhitespace(c) && ! quoted) {
				if (sb.length() == 0) continue;

				result.add(sb.toString());
				sb = new StringBuilder();
				continue;
			}
			sb.append(c);
		}
		if (sb.length() > 0) result.add(sb.toString());
		return result.toArray(new String[0]);
	}

	private boolean processCommand(String[] args) throws MWWebServiceException {
		switch(args[0]) {
			case "help":
			case "h":
				System.out.println("The following commands are available:\n"
						+ "  help                     Print this text\n"
						+ "  list                     List current directory content\n"
						+ "  upload <file> [replicas] Uploads file to current directory\n"
						+ "  download <file>          Download given file\n"
						+ "  remove <file>            Delete given file\n"
						+ "  quit                     Exit this program"
				);
				break;
			case "list":
			case "ls":
				if (args.length > 1) throw new IllegalArgumentException("Usage: list");
				listFiles();
				break;
			case "upload":
			case "up":
			case "u":
				if(args.length < 2 || args.length > 3) throw new IllegalArgumentException("Usage: upload <file> [replicas]");

				int replicas = 1;
				if (args.length == 3) replicas = tryParseInt(args[2], -1);
				if (replicas < 1 || replicas > 100) {
					throw new IllegalArgumentException("Bad number of replicas specified.");
				}

				uploadFile(args[1], replicas);
				break;
			case "download":
			case "down":
			case "d":
				if (args.length != 2) throw new IllegalArgumentException("Usage: download <file>");
				downloadFile(args[1]);
				break;
			case "remove":
			case "rm":
				if (args.length != 2) throw new IllegalArgumentException("Usage: remove <file>");
				removeFile(args[1]);
				break;
			case "exit":
			case "quit":
			case "x":
			case "q":
				return false;
			default:
				throw new IllegalArgumentException("Unknown command: " + args[0] + "\nUse \"help\" to list available commands");
		}
		return true;
	}

	@SuppressWarnings("SameParameterValue")
	private static int tryParseInt(String str, int fallback) {
		try {
			return Integer.parseInt(str);
		} catch (NumberFormatException ignore) {}
		return fallback;
	}

	public static void main(String[] args) {
		if (args.length != 1) {
			System.err.println("Usage: MWDFSClient <namenode>");
			System.exit(1);
		}

		new MWDFSClient(args[0]).shell();
	}
}
