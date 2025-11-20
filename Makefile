PUB=/proj/i4mw/pub/aufgabe2/
CP="$(PUB)/jaxrs-ri-2.45/*:$(PUB)/openstack4j-3.12/*:$(PUB)/aws-java-sdk-2.28.21/*:build"
JAVA=java -cp "$(CP)"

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
