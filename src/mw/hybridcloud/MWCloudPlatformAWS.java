package mw.hybridcloud;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkServiceException;
import software.amazon.awssdk.core.waiters.WaiterResponse;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.Datapoint;
import software.amazon.awssdk.services.cloudwatch.model.Dimension;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricStatisticsRequest;
import software.amazon.awssdk.services.cloudwatch.model.GetMetricStatisticsResponse;
import software.amazon.awssdk.services.cloudwatch.model.Statistic;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.CreateTagsRequest;
import software.amazon.awssdk.services.ec2.model.CreateTagsResponse;
import software.amazon.awssdk.services.ec2.model.DescribeInstancesRequest;
import software.amazon.awssdk.services.ec2.model.DescribeInstancesResponse;
import software.amazon.awssdk.services.ec2.model.Ec2Exception;
import software.amazon.awssdk.services.ec2.model.Instance;
import software.amazon.awssdk.services.ec2.model.InstanceStateName;
import software.amazon.awssdk.services.ec2.model.InstanceType;
import software.amazon.awssdk.services.ec2.model.Reservation;
import software.amazon.awssdk.services.ec2.model.RunInstancesRequest;
import software.amazon.awssdk.services.ec2.model.RunInstancesResponse;
import software.amazon.awssdk.services.ec2.model.Tag;
import software.amazon.awssdk.services.ec2.model.TerminateInstancesRequest;
import software.amazon.awssdk.services.ec2.model.TerminateInstancesResponse;
import software.amazon.awssdk.services.ec2.waiters.Ec2Waiter;


/**
 * AWS-Implementierung der Cloud-Plattform.
 *
 * Annahmen/Ziel:
 * - Verwendet das Default-Credential- und -Region-Handling des AWS SDK (z. B. aus ~/.aws/credentials und ~/.aws/config).
 * - Blockierendes Starten bis Zustand "running" erreicht ist und eine (öffentliche) IP-Adresse vorliegt.
 * - Auflisten und Löschen von Instanzen über dieselbe Schnittstelle.
 * - Optional: CPU-Auslastung über CloudWatch (Average CPUUtilization) für ein Zeitfenster.
 *
 * Wichtige Zuordnung aus MWVirtualMachineConfig:
 * - imageId        → AMI-ID (z. B. "ami-0123456789abcdef0")
 * - keyName        → Name des Keypairs
 * - securityGroup  → Security-Group (ID "sg-..." bevorzugt; Name wird als Fallback unterstützt)
 * - networkId      → Subnet-ID (z. B. "subnet-...")
 * - flavorName     → EC2-Instanztyp als String (z. B. "t2.nano"). Wenn leer → Default t2.nano
 * - userData       → wird Base64-kodiert an EC2 übergeben
 */
public class MWCloudPlatformAWS implements MWCloudPlatform {

    // Standard-Timeouts und Polling-Intervalle für blockierende Operationen
    //private static final Duration START_TIMEOUT = Duration.ofMinutes(10);
    private static final Duration PUBLIC_IP_TIMEOUT = Duration.ofMinutes(5);

    private final Region region;
    private final Ec2Client ec2;
    private final CloudWatchClient cloudWatch;

    public MWCloudPlatformAWS() {
        Region detected = Region.of(System.getenv().getOrDefault("AWS_REGION",
                System.getProperty("aws.region", "eu-west-1")));
        this.region = detected;

        // Anmerkung: DefaultCredentialsProvider liest Profile, Env Vars, EC2/ECS-Rollen usw.
        this.ec2 = Ec2Client.builder()
                .region(region)
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();

        this.cloudWatch = CloudWatchClient.builder()
                .region(region)
                .credentialsProvider(DefaultCredentialsProvider.create())
                .build();
    }


    @Override
    public MWVirtualMachine startVM(MWVirtualMachineConfig conf) throws MWCloudException {
        if (conf == null) throw new MWCloudException("Konfiguration darf nicht null sein.");
        if (isBlank(conf.imageId)) throw new MWCloudException("imageId (AMI) muss gesetzt sein.");
        if (isBlank(conf.keyName)) throw new MWCloudException("keyName (EC2 Keypair) muss gesetzt sein.");
        if (isBlank(conf.networkId)) throw new MWCloudException("networkId (Subnet-ID) muss gesetzt sein.");
        if (isBlank(conf.vmName)) throw new MWCloudException("vmName muss gesetzt sein.");


        InstanceType instanceType = InstanceType.fromValue(
                isBlank(conf.flavorName) ? "t2.nano" : conf.flavorName
        );

        String userDataB64 = null;
        if (!isBlank(conf.userData)) {
            userDataB64 = Base64.getEncoder()
                    .encodeToString(conf.userData.getBytes(StandardCharsets.UTF_8));
        }

        try {
            // --- RunInstancesRequest vorbereiten ---
            RunInstancesRequest.Builder runReq = RunInstancesRequest.builder()
                    .imageId(conf.imageId)
                    .instanceType(instanceType)
                    .minCount(1)
                    .maxCount(1)
                    .keyName(conf.keyName)
                    .subnetId(conf.networkId);

            // Security Group: bevorzugt ID (sg-...), sonst Gruppenname
            if (!isBlank(conf.securityGroup)) {
                if (conf.securityGroup.startsWith("sg-")) {
                    runReq = runReq.securityGroupIds(conf.securityGroup);
                } else {
                    // Fallback (für Classic/ältere Setups). In VPC-Umgebungen sind IDs üblich.
                    runReq = runReq.securityGroups(conf.securityGroup);
                }
            }

            if (userDataB64 != null) {
                runReq = runReq.userData(userDataB64);
            }

            // --- Instanz starten ---
            RunInstancesResponse runResp = ec2.runInstances(runReq.build());
            String instanceId = runResp.instances().get(0).instanceId();

            // "Name"-Tag setzen (damit listVMs() den Namen anzeigen kann)
            createNameTag(instanceId, conf.vmName);

            // --- Blockierendes Warten bis "running" ---
            Ec2Waiter waiter = Ec2Waiter.create();
            WaiterResponse<DescribeInstancesResponse> runningWait =
                    waiter.waitUntilInstanceRunning(DescribeInstancesRequest.builder()
                            .instanceIds(instanceId).build());

            // Prüfen, ob der Waiter erfolgreich war
            runningWait.matched().response().orElseThrow(() ->
                    new MWCloudException("Instanz wurde nicht 'running' innerhalb des AWS-Waiters."));

            // --- Optional: auf Public IP warten (wenn benötigt) ---
            String publicIp = waitForPublicIp(instanceId, PUBLIC_IP_TIMEOUT);

            // Rückgabeobjekt bauen
            MWVirtualMachine vm = new MWVirtualMachine(instanceId, conf.vmName, publicIp == null ? "" : publicIp);
            vm.lastState = "running";
            return vm;

        } catch (SdkServiceException e) {
            throw new MWCloudException("Fehler beim Starten der AWS-Instanz: " + e.getMessage(), e);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new MWCloudException("Warten auf Instanzstatus unterbrochen.", ie);
        } catch (Exception ex) {
            throw new MWCloudException("Unerwarteter Fehler beim Starten: " + ex.getMessage(), ex);
        }
    }

    @Override
    public void deleteVM(MWVirtualMachine vmRef) throws MWCloudException{
        if (vmRef == null || isBlank(vmRef.vmId)) {
            throw new MWCloudException("VM-Referenz oder vmId ist ungültig.");
        }

        try {
            TerminateInstancesRequest req = TerminateInstancesRequest.builder()
                    .instanceIds(vmRef.vmId)
                    .build();
            TerminateInstancesResponse resp = ec2.terminateInstances(req);

            // Optional: bis "terminated" warten (robusteres Verhalten)
            Ec2Waiter waiter = Ec2Waiter.create();
            WaiterResponse<DescribeInstancesResponse> termWait =
                    waiter.waitUntilInstanceTerminated(DescribeInstancesRequest.builder()
                            .instanceIds(vmRef.vmId).build());
            termWait.matched(); // löst ggf. Exception aus, wenn fehlgeschlagen

        } catch (SdkServiceException e) {
            throw new MWCloudException("Fehler beim Terminieren der Instanz: " + e.getMessage(), e);
        } catch (Exception ex) {
            throw new MWCloudException("Unerwarteter Fehler beim Löschen: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<MWVirtualMachine> listVMs() throws MWCloudException, Ec2Exception {
        try {
            List<MWVirtualMachine> result = new ArrayList<>();

            // Wir listen nur "sichtbare" Instanzen – ohne Filter: alle in der Region
            DescribeInstancesRequest req = DescribeInstancesRequest.builder().build();
            DescribeInstancesResponse resp = ec2.describeInstances(req);

            for (Reservation r : resp.reservations()) {
                for (Instance in : r.instances()) {
                    String name = extractNameTag(in);
                    String publicIp = in.publicIpAddress() == null ? "" : in.publicIpAddress();

                    MWVirtualMachine vm = new MWVirtualMachine(in.instanceId(), name, publicIp);
                    vm.lastState = mapState(in.state().name());
                    result.add(vm);
                }
            }

            return result;
        } catch (SdkServiceException e) {
            throw new MWCloudException("Fehler beim Auflisten der Instanzen: " + e.getMessage(), e);
        } catch (Exception ex) {
            throw new MWCloudException("Unerwarteter Fehler beim Auflisten: " + ex.getMessage(), ex);
        }
    }

    @Override
    public Double getCPUUsage(MWVirtualMachine vm, int seconds) throws MWCloudException {
        // Sie fragt den Durchschnitt der CPU-Utilization (%) im angegebenen Zeitfenster ab.
        if (vm == null || isBlank(vm.vmId)) {
            throw new MWCloudException("VM-Referenz oder vmId ist ungültig.");
        }
        if (seconds <= 0) {
            throw new MWCloudException("seconds muss > 0 sein.");
        }

        try {
            Instant end = Instant.now();
            Instant start = end.minusSeconds(seconds);

            // CloudWatch: Namespace/AWS/EC2, Metrik CPUUtilization, Dimension InstanceId
            Dimension dim = Dimension.builder()
                    .name("InstanceId")
                    .value(vm.vmId)
                    .build();

            // Period: wähle kleinsten sinnvollen Schritt (mind. 60s bei Standardauflösung)
            int period = Math.max(60, seconds / 5); // grobe Heuristik: 5 Datenpunkte

            GetMetricStatisticsRequest req = GetMetricStatisticsRequest.builder()
                    .namespace("AWS/EC2")
                    .metricName("CPUUtilization")
                    .dimensions(dim)
                    .startTime(start)
                    .endTime(end)
                    .period(period)
                    .statistics(Statistic.AVERAGE)
                    .build();

            GetMetricStatisticsResponse resp = cloudWatch.getMetricStatistics(req);
            List<Datapoint> dps = resp.datapoints();
            if (dps == null || dps.isEmpty()) {
                return null; // Keine Daten verfügbar (z. B. Instanz zu frisch)
            }

            // Durchschnitt über die gemeldeten "Average"-Werte bilden
            double sum = 0.0;
            int n = 0;
            for (Datapoint dp : dps) {
                if (dp.average() != null) {
                    sum += dp.average();
                    n++;
                }
            }
            return n == 0 ? null : (sum / n);

        } catch (SdkServiceException e) {
            throw new MWCloudException("Fehler beim Abrufen der CPU-Metrik: " + e.getMessage(), e);
        } catch (Exception ex) {
            throw new MWCloudException("Unerwarteter Fehler bei CPU-Metrik: " + ex.getMessage(), ex);
        }
    }


    // Wartet bis eine Public IPv4 zugewiesen ist oder bis Timeout erreicht ist.
    private String waitForPublicIp(String instanceId, Duration timeout) throws InterruptedException, MWCloudException {
        Instant deadline = Instant.now().plus(timeout);

        while (Instant.now().isBefore(deadline)) {
            DescribeInstancesResponse resp = ec2.describeInstances(
                    DescribeInstancesRequest.builder().instanceIds(instanceId).build()
            );

            for (Reservation r : resp.reservations()) {
                for (Instance in : r.instances()) {
                    String ip = in.publicIpAddress();
                    if (ip != null && !ip.isEmpty()) {
                        return ip;
                    }
                    // Falls Instanz einen "negativen" Zustand erreicht → früh abbrechen
                    if (in.state().name() == InstanceStateName.TERMINATED
                            || in.state().name() == InstanceStateName.SHUTTING_DOWN
                            || in.state().name() == InstanceStateName.STOPPED
                            || in.state().name() == InstanceStateName.STOPPING) {
                        throw new MWCloudException("Instanz befindet sich in ungültigem Zustand: " + in.state().nameAsString());
                    }
                }
            }
            Thread.sleep(3000);
        }
        // Kein harter Fehler – manche Setups haben absichtlich keine öffentliche IP.
        return null;
    }

    // Setzt das Name-Tag für die Instanz (wichtig für listVMs() → vmName).
    private void createNameTag(String instanceId, String name) {
        if (isBlank(name)) return;
        CreateTagsRequest tagReq = CreateTagsRequest.builder()
                .resources(instanceId)
                .tags(Tag.builder().key("Name").value(name).build())
                .build();
        CreateTagsResponse ignored = ec2.createTags(tagReq);
    }

    // Extrahiert den "Name"-Tag aus einer Instanz (oder liefert die InstanceId als Fallback).
    private String extractNameTag(Instance in) {
        if (in == null || in.tags() == null) return in == null ? "" : in.instanceId();
        for (Tag t : in.tags()) {
            if ("Name".equals(t.key())) return t.value();
        }
        return in.instanceId();
    }

    // Mappt den EC2-Zustand in ein einfaches, plattformunabhängiges Label.
    private String mapState(InstanceStateName name) {
        if (name == null) return "unknown";
        switch (name) {
            case PENDING: return "pending";
            case RUNNING: return "running";
            case STOPPING: return "stopping";
            case STOPPED: return "stopped";
            case SHUTTING_DOWN: return "shutting-down";
            case TERMINATED: return "terminated";
            default: return name.toString().toLowerCase();
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
