JAVA=java -cp "/proj/i4mw/pub/aufgabe1/jaxrs-ri-2.45/*:build"

compile: mw/**/**
	javac mw/**/** -d build -cp "/proj/i4mw/pub/aufgabe1/jaxrs-ri-2.45/*:build"

aufgabe111: compile
	$(JAVA) mw.client.MWRegistryClient

aufgabe112: compile
	$(JAVA) mw.client.MWWebServiceClient

aufgabe121: compile
	$(JAVA) mw.path.MWPathServer
