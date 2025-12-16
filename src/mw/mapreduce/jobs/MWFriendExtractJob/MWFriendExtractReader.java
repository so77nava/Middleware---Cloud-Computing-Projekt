package mw.mapreduce.jobs.MWFriendExtractJob;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;
import mw.mapreduce.util.MWSplitTextFileInput;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MWFriendExtractReader implements MWReader<MWPair<String,String>> {

    private final MWSplitTextFileInput lineReader;
    String id;
    Pattern ID_PATTERN = Pattern.compile("facebook\\.com(/people/[^/]+)?/([a-zA-Z0-9]+)");
    public MWFriendExtractReader(String inputFile , long start , long length) throws IOException {
        this.lineReader = new MWSplitTextFileInput(inputFile,start,length);
        id = getNextId();
    }


    @Override
    public MWPair<String, String> read() throws IOException {
        String line;
        while((line = lineReader.readLine()) != null){
            line = line.trim();
            if(line.contains("</html>")){
                id = getNextId();
            }
            if(line.contains("rel=\"friend\"") && !line.contains("img class=")){
                String friendId = getNextFriendId(line);
                if(friendId != null){
                    return new MWPair<>(id,friendId);
                }
            }
        }

        if(id != null){ // force till you end profile
            while((line = lineReader.forceReadLine()) != null){
                line = line.trim();
                if(line.contains("</html>")){
                    id = null;
                    return null;
                }
                if(line.contains("rel=\"friend\"") && !line.contains("img class=")){
                    String friendId = getNextFriendId(line);
                    if(friendId != null){
                        return new MWPair<>(id,friendId);
                    }
                }
            }
        }
        return null;
    }


    private String getNextId() throws IOException {
        String line;
        String id;
        boolean inPage = false;
        while((line = lineReader.readLine()) != null) {
            line = line.trim();
            // read id
            if(line.contains("<html")){
                inPage = true;
                continue;
            }
            if (line.contains("id=\"next\"")) {
                id = getIdFromLine(line);
                if(id != null){
                    return id;
                }
            }
        }
        if(inPage){ // already in page force get id
            while((line = lineReader.forceReadLine()) != null) {
                if (line.contains("id=\"next\"")) {
                    id = getIdFromLine(line);
                    if(id != null){
                        return id;
                    }
                }
            }
        }
        return null;
    }

    private String getNextFriendId(String line) {
        String[] keyValuePairs = line.split(" ");
        for(String pair : keyValuePairs){
            String key = pair.split("=")[0];
            if(key.equalsIgnoreCase("href")){
                String friendId = extractId(pair.split("=")[1],ID_PATTERN);
                if(friendId != null){
                    return friendId;
                }
            }
        }
        return null;
    }

    private String getIdFromLine(String line){
        if (line.startsWith("<input")) {
            String[] keyValuePairs = line.split(" ");
            for (String pair : keyValuePairs) {
                String[] keyValue = pair.split("=");
                if(keyValue.length == 2){
                    if (keyValue[0].equals("value")) {
                        id = extractId(keyValue[1],ID_PATTERN);
                        if(id != null){
                            return id;
                        }
                    }
                }

            }
        }

        return null;
    }

    private String extractId(String value, Pattern regexPattern){
        Matcher matcher = regexPattern.matcher(value);
        if (matcher.find()) {
            return matcher.group(2);
        }
        return null;
    }
}
