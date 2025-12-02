package mw.dfsclient;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.LinkedList;
import java.util.Map;
import java.util.Arrays;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import mw.namenode.MWFileMetaData;

public class MWDFSClient {
	// JAX-RS HTTP Client to reach namenode specified at command line
	private final WebTarget namenode;
	private static final int BLOCK_SIZE = 1<<20;

	public MWDFSClient(String namenode_str) {
		Client client = ClientBuilder.newClient();
		namenode = client.target("http://" + namenode_str + "/namenode");
	}


	// ##############################
	// # LOW-LEVEL PROTOCOL HELPERS #
	// ##############################

	private void uploadBlock(String dataserver, String blockid, byte[] data) throws MWWebServiceException {
		Client client = ClientBuilder.newClient();
		WebTarget target = client.target("http://" + dataserver).path("datablock").path(blockid);
		Response resp = target.request().post(Entity.entity(data, MediaType.APPLICATION_OCTET_STREAM));
		if (resp.getStatus() != 200) {
			throw new MWWebServiceException("Invalid datablock status " + resp.getStatus());
		} else {
			return;
		}
	}

	private byte[] downloadBlock(String dataserver, String blockid) throws MWWebServiceException {
		Client client = ClientBuilder.newClient();
		WebTarget target = client.target("http://" + dataserver).path("datablock").path(blockid);
		Response resp = target.request().get();
		if (resp.getStatus() != 200) {
			throw new MWWebServiceException("Invalid datablock status" + resp.getStatus());
		} else {
			return resp.readEntity(byte[].class);
		}
	}


	// ###########################
	// # COMMAND IMPLEMENTATIONS #
	// ###########################

	private void listFiles() throws MWWebServiceException {
		Response resp = namenode.request().get();
		if (resp.getStatus() != 200) {
			throw new MWWebServiceException("Error on getting file");
		}
		Map<String, Integer> metadata = resp.readEntity(Map.class);
		for(Map.Entry<String, Integer> entry : metadata.entrySet()) {
			System.out.println(String.format("%s %s", entry.getKey(), entry.getValue()));
		}
	}

	private void uploadFile(String path, int replicas) throws MWWebServiceException {
		try {
			FileInputStream fis = new FileInputStream(path);
			DataInputStream dis = new DataInputStream(new BufferedInputStream(fis));
			
			Response resp = namenode.path(path).path("lock").request().post(null);
			if (resp.getStatus() != 200) { //TODO move to thread renew
				throw new MWWebServiceException("Error on getting lease: " + resp.getStatusInfo());
			}
			String lease = resp.readEntity(String.class);

			
			MWFileMetaData.MWFile metadata = new MWFileMetaData.MWFile();
			
			byte[] buffer = new byte[BLOCK_SIZE];
			int readBytes;
			while ((readBytes = dis.read(buffer)) != -1) {
System.err.println("read data");
				resp = namenode.path(path).path("alloc").request().post(null);
				if (resp.getStatus() != 200) {
					throw new MWWebServiceException("Error on alloc block: " + resp.getStatusInfo());
				}
				MWFileMetaData.FileBlock block = resp.readEntity(MWFileMetaData.FileBlock.class);
				metadata.blocks.add(block);
				metadata.filesize += readBytes;
				if (readBytes < BLOCK_SIZE) {
					byte[] bufferSmall = Arrays.copyOf(buffer, readBytes);
					uploadBlock(block.servers.get(0), block.id, bufferSmall);
					break;
				} else {
					uploadBlock(block.servers.get(0), block.id, buffer);
				}
			}

			resp = namenode.path(path).path("commit").queryParam("lease", lease).request().post(Entity.entity(metadata, MediaType.APPLICATION_JSON));
			if (resp.getStatus() != 200) {
				throw new MWWebServiceException("Error on commit: " + resp.getStatusInfo());
			}
			
			resp = namenode.path(path).path("unlock").queryParam("lease", lease).request().post(null);
			if (resp.getStatus() != 200) {
				throw new MWWebServiceException("Error on unlock: " + resp.getStatusInfo());
			}
		} catch (IOException ioe) {
			throw new MWWebServiceException("IO Error");
		}
	}

	private void downloadFile(String path) throws MWWebServiceException {
		try {
System.err.println("HALSDOIHJUDHFOLK");
			Response resp = namenode.path(path).request().get();
			if (resp.getStatus() != 200) {
				throw new MWWebServiceException("Error on getting file");
			}
System.err.println(resp);
			MWFileMetaData.MWFile metadata = resp.readEntity(MWFileMetaData.MWFile.class);
			System.err.println(metadata);
			FileOutputStream fos = new FileOutputStream(path);
			DataOutputStream dos = new DataOutputStream(new BufferedOutputStream(fos));
			for (MWFileMetaData.FileBlock block : metadata.blocks) {
				System.err.println("Getting block");
				for (String server : block.servers) {
					byte[] data = downloadBlock(server, block.id);
					dos.write(data);
				}
			}
			dos.flush(); // Puffer leeren
			fos.getChannel().force(true);
		} catch (IOException ioe) {
			throw new MWWebServiceException("IO Error");
		}
	}

	private void removeFile(String path) throws MWWebServiceException {
		Response resp = namenode.path(path).request().delete();
		if (resp.getStatus() != 200) {
			throw new MWWebServiceException("Error on deleting file");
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
