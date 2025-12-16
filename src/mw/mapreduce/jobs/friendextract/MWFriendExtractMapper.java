package mw.mapreduce.jobs.friendextract;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import mw.mapreduce.core.MWContext;
import mw.mapreduce.core.MWMapper;

/**
 * Mapper für friendextract:
 * Input:  <profileIndex>\t<kompletter HTML-Profiltext>
 * Output: <OwnerID>\t<FriendID> und <FriendID>\t<OwnerID> (beidseitig)
 */
public class MWFriendExtractMapper extends MWMapper {

    // Owner-ID: <input ... id="next" ... value="http://www.facebook.com/0zzymandias" ...>
    private static final Pattern OWNER_ID_PATTERN = Pattern.compile(
            "id=\"next\"[^>]*value=\"http://www\\.facebook\\.com/([^\"/]+)\""
    );

    // Friend-Link: ... href="http://www.facebook.com/people/Name/730106348" ... rel="friend" ...
    // Wir suchen eine href-URL zu facebook.com und nehmen die letzte Path-Komponente als ID,
    // aber nur auf Zeilen, die rel="friend" enthalten.
    private static final Pattern FRIEND_HREF_PATTERN = Pattern.compile(
            "href=\"http://www\\.facebook\\.com/[^\" ]+\""
    );

    @Override
    protected void map(String key, String value, MWContext<String> context) throws Exception {
        if (value == null || value.isBlank()) {
            return;
        }

        String ownerId = extractOwnerId(value);
        if (ownerId == null || ownerId.isBlank()) {
            // Ohne Owner-ID ist das Profil nicht verwertbar
            return;
        }

        Set<String> friendIds = extractFriendIds(value);

        // Für jede Freundschaft beide Richtungen ausgeben
        for (String fid : friendIds) {
            if (fid == null || fid.isBlank()) {
                continue;
            }
            // owner -> friend
            context.write(ownerId, fid);
            // friend -> owner
            context.write(fid, ownerId);
        }
    }

    private String extractOwnerId(String profileHtml) {
        Matcher m = OWNER_ID_PATTERN.matcher(profileHtml);
        if (m.find()) {
            return m.group(1).trim();
        }
        return null;
    }

    private Set<String> extractFriendIds(String profileHtml) {
        Set<String> ids = new HashSet<>();

        // Wir arbeiten zeilenweise, weil rel="friend" im readme als Marker genannt ist.
        // Dadurch reduzieren wir False Positives.
        String[] lines = profileHtml.split("\n");
        for (String line : lines) {
            if (!line.contains("rel=\"friend\"")) {
                continue;
            }

            Matcher m = FRIEND_HREF_PATTERN.matcher(line);
            while (m.find()) {
                String hrefChunk = m.group(); // href="http://www.facebook.com/...."
                String url = hrefChunk.substring("href=\"".length(), hrefChunk.length() - 1);

                String id = extractLastPathSegment(url);
                if (id != null && !id.isBlank()) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    private String extractLastPathSegment(String url) {
        if (url == null) {
            return null;
        }
        int lastSlash = url.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash == url.length() - 1) {
            return null;
        }
        return url.substring(lastSlash + 1).trim();
    }
}
