package mw.namenode;

import mw.client.MWRegistryClient;
import mw.client.MWWebServiceClient;
import mw.client.MWWebServiceException;

import java.net.URI;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import javax.inject.Singleton;
import javax.ws.rs.*;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriBuilder;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.concurrent.atomic.AtomicLong;

@Singleton
@Path("namenode")
public class MWNameNode {
	private static ArrayList<String> datanodes = new ArrayList<>();
	private static DataOutputStream log;
	private static FileOutputStream log_fos;
	MWFileMetaData metadata = new MWFileMetaData();

	private synchronized boolean writeLog(String msg) {
		try {
			log.write(msg.getBytes(StandardCharsets.UTF_8));
			log.flush(); // Puffer leeren
			log_fos.getChannel().force(true);
		} catch (IOException e) {
			System.out.println("Failed to flush log");
			return false;
		}
		return true;
	}

	@GET
	@Path("{filename}")
	public Response getFileData(@PathParam("filename") String filename) {
		var ret = metadata.map.get(filename).file;
		if (ret != null) {
			return Response.ok(ret).build();
		} else {
			return Response.status(404).entity("No such file").build();
		}
	}

	@DELETE
	@Path("{filename}")
	public Response unlock(@PathParam("filename") String filename) {
		var file = metadata.map.get(filename);
		if (file == null) {
			return Response.status(404).entity("No such file").build();
		}
		boolean leased = file.lease.compareAndSet(0L, System.currentTimeMillis()); // get lease to prevent writes
		if (!leased) {
			return Response.status(412).entity("File has lease").build();
		}
		if (!writeLog(String.format("D %s\n", filename))) {
			return Response.status(500).entity("Log failed").build();
		}
		boolean success = metadata.map.remove(filename) != null;
		if (success) {
			return Response.ok(null).build();
		} else {
			return Response.status(412).entity("File missing").build();
		}
	}

	@GET
	@Path("")
	public Response getAllFileData() {
		HashMap<String, Long> listing = new HashMap<>();
		for(Map.Entry<String, MWFileMetaData.LeaseUnit> entry : metadata.map.entrySet()) {
			listing.put(entry.getKey(), entry.getValue().file.filesize); // ConcurrentHashMap allows this
		}
		return Response.ok(listing).build();
	}

	MWFileMetaData.LeaseUnit getLeaseCheck(String filename, long clientLease) {
		var v1 = metadata.map.get(filename);
		long lease = v1.lease.get();
		if (lease == 0) return null;
		if (System.currentTimeMillis() - lease > 5_000_000_000L) { // lease expires after 5 seconds
			boolean success = v1.lease.compareAndSet(lease, 0);
			writeLog(String.format("U %s\n", filename));
			if (!success) {
				return null;
			}
		} else if (lease != clientLease) {
			return null;
		}
		var v2 = metadata.map.get(filename); //TODO needed?
		return v1 == v2 ? v1 : null;
	}

	@POST
	@Path("{filename}/lock")
	public Response lock(@PathParam("filename") String filename, @QueryParam("lease") long currentLease) {
		long newLease = System.currentTimeMillis();
		if (currentLease == 0) {
			currentLease = newLease;
		}
		System.out.println("Locking " + filename + currentLease +  "  " + metadata.map.get(filename));
		var file = new MWFileMetaData.LeaseUnit();
		var newFile = metadata.map.putIfAbsent(filename, file);
		if (newFile != null) {
			file = newFile;
		}

		long lease = file.lease.get();
		boolean success;
		if (System.currentTimeMillis() - lease > 5_000_000_000L) { // lease expires after 5 seconds
			success = file.lease.compareAndSet(lease, currentLease);
		} else {
			success = file.lease.compareAndSet(currentLease, newLease);
		}
		System.out.println("after lock "+ file.lease.get());
		if (success && writeLog(String.format("L %s %s\n", filename, newLease))) {
			return Response.ok(newLease).build();
		} else {
			return Response.status(409).entity("File already locked").build();
		}
	}

	@POST
	@Path("{filename}/unlock")
	public Response unlock(@PathParam("filename") String filename, @QueryParam("lease") long oldLease) {
		boolean success = metadata.map.get(filename).lease.compareAndSet(oldLease, 0);
		writeLog(String.format("U %s\n", filename));
		if (success) {
			return Response.ok(null).build();
		} else {
			return Response.status(412).entity("Invalid lease").build();
		}
	}

	@POST
	@Path("{filename}/alloc")
	public Response alloc(@PathParam("filename") String filename, @QueryParam("redundancy") int redundancy) {
	System.out.println("alloc " + filename + redundancy);
		if (redundancy == 0) {
			redundancy = 1;
		} else if (redundancy > datanodes.size()) {
			return Response.status(500).entity("Cannot satisfy redundancy").build();
		}
		MWFileMetaData.FileBlock block = new MWFileMetaData.FileBlock();
		block.id = Long.toString(metadata.idCounter.getAndIncrement());
		for (int i = 0; i < redundancy; i++) {
			String server = datanodes.get((int) (datanodes.size() * Math.random()));
			if (block.servers.contains(server)) {
				i--; // TODO inefficient
			} else {
				block.servers.add(server);
			}
		}
		if (!writeLog(String.format("I %s\n", block.id))) {
			return Response.status(500).entity("Log failed").build();
		}
		return Response.ok(block).build();
	}

	@POST
	@Path("{filename}/commit")
	public Response commit(@PathParam("filename") String filename, @QueryParam("lease") long lease, MWFileMetaData.MWFile newFile) {
	System.out.println("commit " + filename + newFile);
		var file = getLeaseCheck(filename, lease);
		if (file == null) {
			return Response.status(412).entity("Invalid lease").build();
		}
		if (!writeLog(String.format("C %s %s %s\n", filename, newFile.blocks, newFile.filesize))) {
			return Response.status(500).entity("Log failed").build();
		}
		file.file = newFile; // this is atomic
		return Response.ok(null).build();
	}

	public static void main(String[] args) {
		for (int i = 0; i < args.length; i++) {
			datanodes.add(args[i]);
		}
		if (datanodes.size() < 1) {
			System.out.println("No datanodes");
			return;
		}
		URI uri = UriBuilder.fromUri("http://[::]/").port(60998).build();
		try {
			log_fos = new FileOutputStream("namenode.log");
			log = new DataOutputStream(new BufferedOutputStream(log_fos));
		} catch (IOException e) {
			System.out.println("Failed to open log");
			return;
		}
		try {
			// MWRegistryClient registry = new MWRegistryClient();
			String ip = InetAddress.getLocalHost().getHostAddress().toString();
			System.out.println("Server IP:" + ip);
			// registry.putValue("gruppe8", "path-nick", "address", String.format("http://%s:60998/path", ip));
		} catch (UnknownHostException e)  {
			System.out.println("Failed to get server IP");
		} /*catch (MWWebServiceException e) {
			System.out.println("Failed to set value in registry: " + e.getMessage());
		}*/
		ResourceConfig config = new ResourceConfig(MWNameNode.class);
		GrizzlyHttpServerFactory.createHttpServer(uri, config);
	}
}
