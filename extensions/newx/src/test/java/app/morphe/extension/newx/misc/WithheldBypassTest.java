package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

public final class WithheldBypassTest {

    @Test
    public void validatesRelayAndFallbackUrls() {
        assertTrue(WithheldBypass.isValidHttpUrl(""));
        assertTrue(WithheldBypass.isValidHttpUrl("   "));
        assertTrue(WithheldBypass.isValidHttpUrl("https://relay.example.com"));
        assertTrue(WithheldBypass.isValidHttpUrl("http://127.0.0.1:8787"));
        assertFalse(WithheldBypass.isValidHttpUrl("ftp://relay.example.com"));
        assertFalse(WithheldBypass.isValidHttpUrl("not a url"));
        assertFalse(WithheldBypass.isValidHttpUrl("https://"));
    }

    @Test
    public void parsesAndValidatesProxyUrls() {
        assertTrue(WithheldBypass.isValidProxyUrl(""));
        assertNull(WithheldBypass.parseProxyConfig(""));

        WithheldBypass.ProxyConfig socks =
                WithheldBypass.parseProxyConfig("socks5://user%40mail:p%3Ass@proxy.example.com:1080");
        assertNotNull(socks);
        assertEquals(Proxy.Type.SOCKS, socks.type);
        assertEquals("proxy.example.com", socks.host);
        assertEquals(1080, socks.port);
        assertEquals("user@mail", socks.username);
        assertEquals("p:ss", socks.password);

        WithheldBypass.ProxyConfig http = WithheldBypass.parseProxyConfig("http://127.0.0.1:8080");
        assertNotNull(http);
        assertEquals(Proxy.Type.HTTP, http.type);
        assertEquals("127.0.0.1", http.host);
        assertEquals(8080, http.port);
        assertEquals("", http.username);

        assertFalse(WithheldBypass.isValidProxyUrl("https://proxy.example.com:443"));
        assertFalse(WithheldBypass.isValidProxyUrl("socks5://proxy.example.com"));
        assertFalse(WithheldBypass.isValidProxyUrl("socks5://proxy.example.com:70000"));
    }

    @Test
    public void rewritesWithheldTweetTombstoneUsingFallback() throws Exception {
        String raw = new JSONObject()
                .put("data", new JSONObject()
                        .put("tweetResult", new JSONObject()
                                .put("result", new JSONObject()
                                        .put("__typename", "TweetTombstone")
                                        .put("rest_id", "1234567890")
                                        .put("tombstone", new JSONObject()
                                                .put("text", new JSONObject()
                                                        .put("text", "This Post has been withheld in response to a report from the copyright holder."))))))
                .toString();

        String fxResponse = new JSONObject()
                .put("code", 200)
                .put("tweet", new JSONObject()
                        .put("text", "Recovered tweet body")
                        .put("author", new JSONObject()
                                .put("screen_name", "example_user")
                                .put("name", "Example User")))
                .toString();

        String rewritten = WithheldBypass.rewriteGraphQlJson(
                raw,
                null,
                null,
                path -> "/i/status/1234567890".equals(path) ? fxResponse : null
        );

        JSONObject textObj = new JSONObject(rewritten)
                .getJSONObject("data")
                .getJSONObject("tweetResult")
                .getJSONObject("result")
                .getJSONObject("tombstone")
                .getJSONObject("text");
        String updatedText = textObj.getString("text");
        assertTrue(updatedText.contains("@example_user"));
        assertTrue(updatedText.contains("Recovered tweet body"));
    }

    @Test
    public void clearsWithheldUserMetadataAndRestoresProfile() throws Exception {
        String raw = new JSONObject()
                .put("data", new JSONObject()
                        .put("user", new JSONObject()
                                .put("result", new JSONObject()
                                        .put("__typename", "User")
                                        .put("core", new JSONObject()
                                                .put("screen_name", "withheld_acct")
                                                .put("name", "withheld_acct"))
                                        .put("profile_bio", new JSONObject()
                                                .put("description", "@withheld_acct has been withheld in XX in response to a legal demand.")
                                                .put("entities", new JSONObject()
                                                        .put("description", new JSONObject()
                                                                .put("urls", new JSONArray().put(new JSONObject().put("url", "https://t.co/help"))))))
                                        .put("legacy", new JSONObject()
                                                .put("withheld_in_countries", new JSONArray().put("XX"))
                                                .put("withheld_scope", "user")))))
                .toString();

        String fxUserResponse = new JSONObject()
                .put("code", 200)
                .put("user", new JSONObject()
                        .put("name", "Real Display Name")
                        .put("description", "Real unwithheld bio")
                        .put("avatar_url", "https://pbs.twimg.com/avatar.jpg")
                        .put("banner_url", "https://pbs.twimg.com/banner.jpg"))
                .toString();

        String rewritten = WithheldBypass.rewriteGraphQlJson(
                raw,
                null,
                null,
                path -> "/withheld_acct".equals(path) ? fxUserResponse : null
        );

        JSONObject result = new JSONObject(rewritten)
                .getJSONObject("data")
                .getJSONObject("user")
                .getJSONObject("result");
        assertEquals(0, result.getJSONObject("legacy").getJSONArray("withheld_in_countries").length());
        assertFalse(result.getJSONObject("legacy").has("withheld_scope"));
        assertEquals("Real Display Name", result.getJSONObject("core").getString("name"));
        assertEquals("Real unwithheld bio", result.getJSONObject("profile_bio").getString("description"));
        assertEquals(0, result.getJSONObject("profile_bio").getJSONObject("entities").getJSONObject("description").getJSONArray("urls").length());
        assertEquals("https://pbs.twimg.com/avatar.jpg", result.getJSONObject("avatar").getString("image_url"));
        assertEquals("https://pbs.twimg.com/banner.jpg", result.getJSONObject("banner").getString("image_url"));
    }

    @Test
    public void filtersClientWithheldHelpersAndHosts() {
        assertNull(WithheldBypass.filterWithheldScope("user"));
        assertEquals(Collections.emptyList(), WithheldBypass.filterWithheldCountries(Collections.singletonList("DE")));
        assertTrue(WithheldBypass.isXApiHost("api.x.com"));
        assertTrue(WithheldBypass.isXApiHost("api.twitter.com"));
        assertTrue(WithheldBypass.isXApiHost("proxsee.pscp.tv"));
        assertTrue(WithheldBypass.isXApiHost("guest.pscp.tv"));
        assertTrue(WithheldBypass.isXApiHost("signer.pscp.tv"));
        assertTrue(WithheldBypass.isXApiHost("api.periscope.tv"));
        assertFalse(WithheldBypass.isXApiHost("pbs.twimg.com"));
    }

    @Test
    public void clearsWithheldForProfilePolicyWithoutFallback() throws Exception {
        String raw = new JSONObject()
                .put("data", new JSONObject()
                        .put("audioSpace", new JSONObject()
                                .put("metadata", new JSONObject()
                                        .put("creator_results", new JSONObject()
                                                .put("result", new JSONObject()
                                                        .put("__typename", "User")
                                                        .put("is_withheld_for_profile_policy", true)
                                                        .put("legacy", new JSONObject()
                                                                .put("withheld_in_countries", new JSONArray().put("SA"))
                                                                .put("is_withheld_for_profile_policy", true)))))))
                .toString();

        String rewritten = WithheldBypass.rewriteGraphQlJson(raw, null, null, path -> null);
        JSONObject creator = new JSONObject(rewritten)
                .getJSONObject("data")
                .getJSONObject("audioSpace")
                .getJSONObject("metadata")
                .getJSONObject("creator_results")
                .getJSONObject("result");
        assertFalse(creator.getBoolean("is_withheld_for_profile_policy"));
        assertFalse(creator.getJSONObject("legacy").getBoolean("is_withheld_for_profile_policy"));
        assertEquals(0, creator.getJSONObject("legacy").getJSONArray("withheld_in_countries").length());
    }

    @Test
    public void detectsWebSocketAndStreamingEndpointsToBypassBufferedRelay() {
        assertTrue(WithheldBypass.isWebSocketEndpoint("https", "chat-ws.x.com", "/ws", null, null));
        assertTrue(WithheldBypass.isWebSocketEndpoint("https", "chatman-prod.pscp.tv", "/chatapi/v1/chat", null, null));
        assertTrue(WithheldBypass.isWebSocketEndpoint("wss", "api.x.com", "/stream", null, null));
        assertFalse(WithheldBypass.isWebSocketEndpoint("https", "api.x.com", "/graphql/abc/HomeTimeline", null, null));

        assertTrue(WithheldBypass.isStreamingEndpoint("GET", "/live-chat", null));
        assertTrue(WithheldBypass.isStreamingEndpoint("GET", "/2/live_pipeline/events", null));
        assertTrue(WithheldBypass.isStreamingEndpoint("GET", "/janus/12345", null));
        assertTrue(WithheldBypass.isStreamingEndpoint("GET", "/custom", "application/x-ndjson"));
        assertFalse(WithheldBypass.isStreamingEndpoint("POST", "/janus/12345", "application/json"));
        assertFalse(WithheldBypass.isStreamingEndpoint("GET", "/1.1/live_video_stream/status/28_1.json", "application/json"));
    }

    @Test
    public void selectiveRelayClassifiesTelemetrySpaceBlocksAndActiveWithheldSignals() {
        assertTrue(WithheldBypass.isTelemetryOrRoutinePath("/1.1/jot/client_event.json"));
        assertTrue(WithheldBypass.isTelemetryOrRoutinePath("/2/badge_count/badge_count.json"));
        assertTrue(WithheldBypass.isTelemetryOrRoutinePath("/graphql/abc/GenerateAttestation"));
        assertTrue(WithheldBypass.isTelemetryOrRoutinePath("/graphql/abc/Hashflags"));
        assertFalse(WithheldBypass.isTelemetryOrRoutinePath("/graphql/abc/UserByScreenName"));

        assertTrue(WithheldBypass.isHomeTimelinePath("/graphql/xyz/HomeTimeline"));
        assertTrue(WithheldBypass.isHomeTimelinePath("/graphql/xyz/HomeLatestTimeline"));
        assertFalse(WithheldBypass.isHomeTimelinePath("/graphql/xyz/UserTweets"));

        assertTrue(WithheldBypass.shouldReplayBlockedSpaceHttp("prod-fastly-ap-south-1.video.pscp.tv", "/live.m3u8", 403));
        assertTrue(WithheldBypass.shouldReplayBlockedSpaceHttp("api.x.com", "/1.1/live_video_stream/status/123.json", 404));
        assertTrue(WithheldBypass.shouldReplayBlockedSpaceHttp("api.x.com", "/1.1/live_video_stream/status/123.json", 405));
        assertTrue(WithheldBypass.shouldReplayBlockedSpaceHttp("api.x.com", "/graphql/abc/AudioSpaceById", 451));
        assertFalse(WithheldBypass.shouldReplayBlockedSpaceHttp("api.x.com", "/graphql/abc/HomeTimeline", 403));
        assertFalse(WithheldBypass.shouldReplayBlockedSpaceHttp("api.x.com", "/graphql/abc/AudioSpaceById", 404));

        assertFalse(WithheldBypass.hasActiveWithheldSignal("{\"withheld_in_countries\":[],\"withheld_scope\":null}", "/graphql/abc/UserByScreenName"));
        assertTrue(WithheldBypass.hasActiveWithheldSignal("{\"withheld_in_countries\":[\"SA\"]}", "/graphql/abc/UserByScreenName"));
        assertTrue(WithheldBypass.hasActiveWithheldSignal("{\"withheld_scope\":\"country\"}", "/graphql/abc/UserTweets"));
        assertTrue(WithheldBypass.hasActiveWithheldSignal("{\"is_withheld_for_profile_policy\":true}", "/graphql/abc/AudioSpaceById"));
        assertTrue(WithheldBypass.hasActiveWithheldSignal("{\"__typename\":\"TweetTombstone\",\"text\":\"This Post is withheld\"}", "/graphql/abc/TweetDetail"));
        assertTrue(WithheldBypass.hasActiveWithheldSignal("{\"__typename\":\"UserUnavailable\"}", "/graphql/abc/AudioSpaceById"));
    }

    @Test
    public void matchesApolloGraphQlResponseContentTypesAndPaths() {
        assertTrue(WithheldBypass.isJsonContentSubtype("json"));
        assertTrue(WithheldBypass.isJsonContentSubtype("graphql-response+json"));
        assertTrue(WithheldBypass.isJsonContentSubtype("problem+json"));
        assertFalse(WithheldBypass.isJsonContentSubtype("html"));
        assertFalse(WithheldBypass.isJsonContentSubtype(null));

        assertTrue(WithheldBypass.isGraphQlPath("/graphql"));
        assertTrue(WithheldBypass.isGraphQlPath("/graphql/xyz/GetUserByScreenNameQuery"));
        assertFalse(WithheldBypass.isGraphQlPath("/1.1/statuses/show.json"));
        assertFalse(WithheldBypass.isGraphQlPath(null));

        assertTrue(WithheldBypass.isRestApiJsonPath("/1.1/search/typeahead.json"));
        assertTrue(WithheldBypass.isRestApiJsonPath("/2/search/adaptive.json"));
        assertFalse(WithheldBypass.isRestApiJsonPath("/1.1/jot/client_event.json"));
        assertFalse(WithheldBypass.isRestApiJsonPath("/2/badge_count/badge_count.json"));
    }

    @Test
    public void coversSpacesMediaSearchHandlesAndTimelineReplyTombstones() throws Exception {
        assertTrue(WithheldBypass.isAudioSpacePath("/graphql/xyz/SpacesTabFeedQuery"));
        assertTrue(WithheldBypass.isAudioSpacePath("/1.1/broadcasts/show.json"));
        assertTrue(WithheldBypass.shouldReplayBlockedSpaceHttp("prod-fastly-ap-south-1.video.pscp.tv", "/live.m3u8", 404));
        assertTrue(WithheldBypass.shouldReplayBlockedMediaHttp("video.twimg.com", "/ext_tw_video/123/pu/pl/master.m3u8", 403, false));
        assertTrue(WithheldBypass.shouldReplayBlockedMediaHttp("video.twimg.com", "/amplify_video/123/vid/720x1280/clip.mp4", 451, false));
        assertFalse(WithheldBypass.shouldReplayBlockedMediaHttp("video.twimg.com", "/ext_tw_video/123/clip.mp4", 404, false));

        assertEquals("aalodah", WithheldBypass.normalizeHandle("@Aalodah"));
        assertEquals("user_123", WithheldBypass.normalizeHandle("  user_123 "));
        assertNull(WithheldBypass.normalizeHandle("search multiple words"));

        assertTrue(WithheldBypass.hasActiveWithheldSignal("{\"__typename\":\"UserUnavailable\",\"message\":\"legal demand\"}", "/graphql/abc/GetUserByScreenNameQuery"));

        String timelineItem = new JSONObject()
                .put("entryId", "tweet-9876543210")
                .put("tweet_results", new JSONObject()
                        .put("result", new JSONObject()
                                .put("__typename", "TweetTombstone")
                                .put("withheld_in_countries", new JSONArray().put("SA"))
                                .put("tombstone", new JSONObject()
                                        .put("text", new JSONObject()
                                                .put("text", "This Post was withheld in response to a legal demand.")))))
                .toString();

        String rewritten = WithheldBypass.rewriteGraphQlJson(timelineItem, null, null, path ->
                "/i/status/9876543210".equals(path) ? "{\"tweet\":{\"text\":\"Restored reply text\"}}" : null);

        JSONObject parsed = new JSONObject(rewritten).getJSONObject("tweet_results").getJSONObject("result");
        assertEquals(0, parsed.getJSONArray("withheld_in_countries").length());
        assertEquals("[Unblocked]:\nRestored reply text", parsed.getJSONObject("tombstone").getJSONObject("text").getString("text"));
        assertEquals(WithheldBypass.DEFAULT_RELAY_URL, WithheldBypass.defaultRelayUrl());
        assertTrue(WithheldBypass.defaultSelectiveRelay());
        assertEquals("https://github.com/crimera/piko/blob/dev/docs/withheld_bypass_relay.md", WithheldTutorialAction.TUTORIAL_URL);
    }

    @Test
    public void preRelaysSilentOmissionFeedTimelinesWhileKeepingOtherOperationsSelective() {
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/HomeTimeline", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/HomeLatestTimeline", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/HomeTimelineQuery", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/ListLatestTweetsTimeline", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/SearchTimeline", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/2/timeline/home.json", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/2/search/adaptive.json", null));

        // Root /graphql with Apollo operationName in query param or header
        assertEquals("HomeTimeline", WithheldBypass.extractGraphQlOperationName("/graphql", "HomeTimeline", null));
        assertEquals("HomeLatestTimeline", WithheldBypass.extractGraphQlOperationName("/graphql", null, "HomeLatestTimeline"));
        assertEquals("UserTweets", WithheldBypass.extractGraphQlOperationName("/graphql/abc/UserTweets", null, null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql", "HomeTimeline"));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql", "HomeLatestTimelineQuery"));

        // Non-feed operations stay selective (not blindly pre-relayed)
        assertFalse(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/UserTweets", "UserTweets"));
        assertFalse(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/UserByScreenName", "UserByScreenName"));
        assertFalse(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/TweetDetail", "TweetDetail"));
        assertFalse(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/FavoriteTweet", "FavoriteTweet"));
        assertFalse(WithheldBypass.isPreRelayTimelineOperation("/1.1/jot/client_event.json", null));
    }

    @Test
    public void learnsWithheldRestIdFromUserResponseForFollowUpUserTweets() throws Exception {
        WithheldBypass.clearWithheldKeysForTests();
        String withheldProfileJson = new JSONObject()
                .put("data", new JSONObject()
                        .put("user", new JSONObject()
                                .put("result", new JSONObject()
                                        .put("__typename", "User")
                                        .put("rest_id", "42424242")
                                        .put("core", new JSONObject().put("screen_name", "WithheldAcct"))
                                        .put("legacy", new JSONObject()
                                                .put("withheld_in_countries", new JSONArray().put("SA"))
                                                .put("withheld_scope", "user")))))
                .toString();

        WithheldBypass.recordWithheldResponseKeys(withheldProfileJson);
        assertTrue(WithheldBypass.hasWithheldKey("id:42424242"));
        assertTrue(WithheldBypass.hasWithheldKey("sn:withheldacct"));
    }

    @Test
    public void supportsGzipInspectionAndSkipsFallbackFetchOnUnblockedRelayedTimelineUsers() throws Exception {
        assertTrue(WithheldBypass.isSupportedContentEncoding(null));
        assertTrue(WithheldBypass.isSupportedContentEncoding("identity"));
        assertTrue(WithheldBypass.isSupportedContentEncoding("gzip"));
        assertTrue(WithheldBypass.isSupportedContentEncoding("GZIP"));
        assertFalse(WithheldBypass.isSupportedContentEncoding("br"));

        String payload = "{\"data\":{\"home\":\"ok\"}}";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(baos)) {
            gz.write(payload.getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(payload, WithheldBypass.gunzipUtf8(baos.toByteArray()));

        // Relayed timeline user already has real bio; stripping withheld_in_countries must NOT hit fallback API.
        AtomicInteger fallbackCalls = new AtomicInteger();
        String relayedTimelineUser = new JSONObject()
                .put("data", new JSONObject()
                        .put("user", new JSONObject()
                                .put("result", new JSONObject()
                                        .put("__typename", "User")
                                        .put("rest_id", "99887766")
                                        .put("core", new JSONObject()
                                                .put("screen_name", "already_unblocked")
                                                .put("name", "Real Name"))
                                        .put("profile_bio", new JSONObject()
                                                .put("description", "Normal real bio from US relay"))
                                        .put("legacy", new JSONObject()
                                                .put("withheld_in_countries", new JSONArray().put("SA"))))))
                .toString();

        String rewritten = WithheldBypass.rewriteGraphQlJson(relayedTimelineUser, null, null, p -> {
            fallbackCalls.incrementAndGet();
            return null;
        });
        assertEquals(0, fallbackCalls.get());
        JSONObject result = new JSONObject(rewritten).getJSONObject("data").getJSONObject("user").getJSONObject("result");
        assertEquals(0, result.getJSONObject("legacy").getJSONArray("withheld_in_countries").length());
        assertEquals("Normal real bio from US relay", result.getJSONObject("profile_bio").getString("description"));
    }

    @Test
    public void replaysColdLaunchEmptyUserProfileTimelineAndSupportsPostOperationName() throws Exception {
        String emptyTimelineJson = new JSONObject()
                .put("data", new JSONObject()
                        .put("user", new JSONObject()
                                .put("result", new JSONObject()
                                        .put("__typename", "User")
                                        .put("timeline_v2", new JSONObject()
                                                .put("timeline", new JSONObject()
                                                        .put("instructions", new JSONArray()
                                                                .put(new JSONObject().put("type", "TimelineClearCache"))))))))
                .toString();

        String populatedTimelineJson = new JSONObject()
                .put("data", new JSONObject()
                        .put("user", new JSONObject()
                                .put("result", new JSONObject()
                                        .put("timeline_v2", new JSONObject()
                                                .put("tweet_results", new JSONObject()
                                                        .put("result", new JSONObject().put("__typename", "Tweet")))))))
                .toString();

        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql/xyz/UserTweets", null));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "GetUserTweetsQuery"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserPosts"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserMedia"));
        // Verified NewX 12.54.3-prod.01 Apollo GraphQL profile timeline operation names
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql/xyz/UserProfileOriginalsTimelineQuery", null));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserProfileOriginalsTimelineQuery"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserProfileRepliesTimelineQuery"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserProfileNewRepliesTimelineQuery"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserProfileRepostsTimelineQuery"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserProfileMediaTimelineQuery"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserProfileHighlightsTimelineQuery"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "UserWithProfileTweetsQueryV2"));
        assertTrue(WithheldBypass.isUserProfileTimelineOperation("/graphql", "ProfileUserPromotedTimelineQuery"));
        assertFalse(WithheldBypass.isUserProfileTimelineOperation("/graphql/xyz/HomeTimeline", null));
        assertFalse(WithheldBypass.isUserProfileTimelineOperation("/graphql/xyz/GetUserByScreenNameQuery", null));

        // Verified NewX 12.54.3-prod.01 Home/Following/Subscriptions/Lists pre-relay operation names
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/HomeTimelineLatest", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql", "HomeTimelineLatest"));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/HomeTimelineSubscriptions", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql", "HomeTimelineSubscriptions"));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/ListsTimelineQuery", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql", "ListsTimelineQuery"));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/SearchTimelineQuery", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/GetUsersAvatarsByIds", null));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql", "GetUsersAvatarsByIds"));
        assertFalse(WithheldBypass.isPreRelayTimelineOperation("/graphql/xyz/UserProfileOriginalsTimelineQuery", null));

        // Initial page empty -> replay via relay (catches cold-launch race with UserByScreenName)
        assertTrue(WithheldBypass.shouldReplayEmptyUserTimeline("/graphql/xyz/UserTweets", null, null, null, emptyTimelineJson));
        // Populated page -> stay direct (0 relay calls)
        assertFalse(WithheldBypass.shouldReplayEmptyUserTimeline("/graphql/xyz/UserTweets", null, null, null, populatedTimelineJson));
        // Explicit JSON null cursor on initial page -> still initial page, MUST replay
        JSONObject nullCursorVars = new JSONObject().put("rest_id", "123").put("cursor", JSONObject.NULL);
        assertTrue(WithheldBypass.shouldReplayEmptyUserTimeline(
                "/graphql", "UserProfileOriginalsTimelineQuery", null, nullCursorVars, emptyTimelineJson));
        // Paginated page (has cursor) -> stay direct even if end of feed is empty
        JSONObject cursorVars = new JSONObject().put("userId", "123").put("cursor", "DAAHCgAB");
        assertFalse(WithheldBypass.shouldReplayEmptyUserTimeline("/graphql/xyz/UserTweets", null, null, cursorVars, emptyTimelineJson));

        // POST /graphql body operationName extraction
        assertEquals("HomeTimeline", WithheldBypass.extractGraphQlOperationName("/graphql", null, null, "HomeTimeline"));
        assertTrue(WithheldBypass.isPreRelayTimelineOperation("/graphql", "GetHomeLatestTimelineQuery"));
    }

    @Test
    public void extractsBatchRestIdsAndCachesConfirmedEmptyPosts() throws Exception {
        WithheldBypass.clearConfirmedEmptyPostsForTests();
        JSONObject batchVars = new JSONObject()
                .put("rest_ids", new JSONArray().put("104588929").put("1546287232763531264"));
        java.util.List<String> keys = WithheldBypass.extractLookupKeys(null, batchVars);
        assertTrue(keys.contains("id:104588929"));
        assertTrue(keys.contains("id:1546287232763531264"));

        JSONObject postVars = new JSONObject().put("rest_id", "2138112731521933418");
        String emptyPostJson = "{\"data\":{\"tweet_result_by_rest_id\":{}}}";
        assertTrue(WithheldBypass.shouldReplayEmptyUserTimeline("/graphql/abc/GetPostById", null, null, postVars, emptyPostJson));

        // Once relay confirms post is truly empty/deleted, stop replaying it
        WithheldBypass.markConfirmedEmptyPost("2138112731521933418");
        assertFalse(WithheldBypass.shouldReplayEmptyUserTimeline("/graphql/abc/GetPostById", null, null, postVars, emptyPostJson));
    }
}
