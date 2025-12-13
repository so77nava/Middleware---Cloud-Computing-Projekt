PUB=/proj/i4mw/pub/aufgabe2/
CP="$(PUB)/jaxrs-ri-2.45/*:$(PUB)/openstack4j-3.12/*:$(PUB)/aws-java-sdk-2.28.21/*:build:mwdatanode.jar"
JAVA=java -cp $(CP)

compile: mw/**/**
	javac mw/**/** -d build -cp "$(CP)"

aufgabe111: compile
	$(JAVA) mw.client.MWRegistryClient

aufgabe112: compile
	$(JAVA) mw.client.MWWebServiceClient

aufgabe121: compile
	$(JAVA) mw.path.MWPathServer

aufgabe21: compile
	$(JAVA) mw.hybridcloud.MWCloudController

aufgabe3name: compile
	$(JAVA) mw.namenode.MWNameNode localhost:38667 localhost:38668
aufgabe3client: compile
	$(JAVA) mw.dfsclient.MWDFSClient localhost:60998
aufgabe3data:
	$(JAVA) mw.datanode.MWDataNode -p 38667 data1
aufgabe3data2:
	$(JAVA) mw.datanode.MWDataNode -p 38668 data2
