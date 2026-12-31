package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import app.morphe.extension.newx.postfilter.PostFilterRule;
import app.morphe.extension.newx.postfilter.PostFilterRuleStore;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** X shows an opened post missing from the conversation timeline as deleted. */
public class OpenedPostFilterTest {
    enum TimelineType { HOME, CONVERSATION }

    enum VerifiedType { User }

    enum AiSource { AutoDetected }

    private static final class Post {
        final String id;
        final String text;
        boolean verified;
        boolean aiGenerated;
        boolean paidPartnership;
        boolean promoted;
        Post quoted;

        Post(String id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    private static final class Module {
        final String entryId;
        final List<?> children;

        Module(String entryId, List<?> children) {
            this.entryId = entryId;
            this.children = children;
        }
    }

    private static final TimelineModelAccess MODELS = new TimelineModelAccess() {
        @Override boolean isPost(Object value) { return value instanceof Post; }
        @Override boolean isModule(Object value) { return value instanceof Module; }
        @Override Object getModuleItem(Object wrapper) { return wrapper; }
        @Override List<?> getModuleChildren(Object module) { return ((Module) module).children; }
        @Override String getModuleEntryId(Object module) { return ((Module) module).entryId; }
        @Override Object copyModule(Object module, List<?> children, Object displayType) {
            return new Module(((Module) module).entryId, children);
        }
        @Override Object getPostId(Object post) { return ((Post) post).id; }
        @Override String getPostText(Object post) { return ((Post) post).text; }
        @Override String getPostAuthorId(Object post) { return "author-" + ((Post) post).id; }
        @Override String getPostAuthorScreenName(Object post) { return "user" + ((Post) post).id; }
        @Override Object getPostAuthorVerifiedType(Object post) {
            return ((Post) post).verified ? VerifiedType.User : null;
        }
        @Override String getPostQuotedAuthorId(Object post) {
            Post q = ((Post) post).quoted;
            return q == null ? null : "author-" + q.id;
        }
        @Override String getPostQuotedAuthorScreenName(Object post) {
            Post q = ((Post) post).quoted;
            return q == null ? null : "user" + q.id;
        }
        @Override Object getPostQuotedAuthorVerifiedType(Object post) {
            Post q = ((Post) post).quoted;
            return q != null && q.verified ? VerifiedType.User : null;
        }
        @Override Object getPostPromotedMetadata(Object post) { return ((Post) post).promoted ? "ad" : null; }
        @Override Object getContentDisclosure(Object post) {
            Post item = (Post) post;
            return item.aiGenerated || item.paidPartnership ? item : null;
        }
        @Override boolean hasPaidPromotionDisclosure(Object disclosure) { return ((Post) disclosure).paidPartnership; }
        @Override boolean hasAiGeneratedDisclosure(Object disclosure) { return ((Post) disclosure).aiGenerated; }
        @Override Object getAiDetectionSource(Object disclosure) { return AiSource.AutoDetected; }
    };

    private static final PostFilterRuleStore.Snapshot RULES = PostFilterRuleStore.snapshotOf(
            Collections.singletonList(new PostFilterRule("1", "spoiler", true, false, true)));

    private static List<?> filter(boolean conversation, boolean filterThread, Object... items) {
        Set<String> verified = Collections.singleton("User");
        return (List<?>) NewXTimelineFilter.filterTimelineItems(
                Arrays.asList(items), true, true, false, RULES, Collections.singleton("AutoDetected"),
                false, false, verified, Collections.emptySet(), true, filterThread, conversation, MODELS, null);
    }

    private static Post[] filteredPosts() {
        Post keyword = new Post("1", "a spoiler");
        Post ai = new Post("2", "generated");
        ai.aiGenerated = true;
        Post verified = new Post("3", "verified");
        verified.verified = true;
        Post paid = new Post("4", "sponsored");
        paid.paidPartnership = true;
        return new Post[] {keyword, ai, verified, paid};
    }

    @Test public void opensPostsThatEachFilterHidesInFeeds() {
        for (Post post : filteredPosts()) {
            assertEquals(post.text, Collections.emptyList(), filter(false, false, post));
            assertEquals(post.text, Collections.singletonList(post), filter(true, true, post));
        }
    }

    @Test public void keepsFilteringRepliesInConversation() {
        Post opened = new Post("9", "a spoiler");
        Post plain = new Post("8", "plain reply");
        for (Post reply : filteredPosts()) {
            List<?> result = filter(true, true, opened,
                    new Module("conversationthread-7", Arrays.asList(reply, plain)));
            assertEquals(reply.text, 2, result.size());
            assertEquals(reply.text, Collections.singletonList(plain), ((Module) result.get(1)).children);
        }
    }

    @Test public void removesAdsFromConversation() {
        Post opened = new Post("9", "plain");
        Post ad = new Post("5", "buy");
        ad.promoted = true;
        assertEquals(Collections.singletonList(opened), filter(true, false, opened, ad));
    }

    @Test public void filtersPaidPartnershipsIndependentlyOfAdsAndAiDisclosures() {
        Post paid = new Post("1", "sponsored");
        paid.paidPartnership = true;
        Post ai = new Post("2", "generated");
        ai.aiGenerated = true;
        Post plain = new Post("3", "What does paid partnership mean?");
        List<Post> posts = Arrays.asList(paid, ai, plain);

        assertEquals(Arrays.asList(ai, plain), NewXTimelineFilter.filterTimelineItems(
                posts, false, true, false, null, Collections.emptySet(), false, false, Collections.emptySet(),
                Collections.emptySet(), false, false, false, MODELS, null));
        assertEquals(posts, NewXTimelineFilter.filterPromotedItems(posts, true, MODELS));
        assertEquals(Arrays.asList(paid, plain),
                NewXTimelineFilter.filterAiGeneratedPosts(posts, Collections.singleton("AutoDetected"), MODELS));
    }

    @Test public void recognizesOnlyTheConversationTimeline() {
        assertTrue(NewXTimelineFilter.isConversationTimeline(TimelineType.CONVERSATION));
        assertFalse(NewXTimelineFilter.isConversationTimeline(TimelineType.HOME));
        assertFalse(NewXTimelineFilter.isConversationTimeline(null));
    }

    @Test public void hidesQuotePostsOfFilteredVerifiedAccountsWhenEnabled() {
        Post verifiedQuoted = new Post("10", "quoted verified");
        verifiedQuoted.verified = true;
        Post unverifiedQuoted = new Post("11", "quoted plain");

        Post quotingVerified = new Post("12", "look at this");
        quotingVerified.quoted = verifiedQuoted;
        Post quotingUnverified = new Post("13", "plain quote");
        quotingUnverified.quoted = unverifiedQuoted;
        Post plain = new Post("14", "plain post");

        List<Post> items = Arrays.asList(quotingVerified, quotingUnverified, plain);
        Set<String> verified = Collections.singleton("User");
        NewXTimelineFilter.ResultMemo memo = new NewXTimelineFilter.ResultMemo();

        assertEquals(items, NewXTimelineFilter.filterTimelineItems(
                items, false, false, false, null, Collections.emptySet(),
                false, false, verified, Collections.emptySet(), true, false, false, false, MODELS, memo));

        assertEquals(Arrays.asList(quotingUnverified, plain), NewXTimelineFilter.filterTimelineItems(
                items, false, false, false, null, Collections.emptySet(),
                false, false, verified, Collections.emptySet(), true, false, true, false, MODELS, memo));

        assertEquals(items, NewXTimelineFilter.filterTimelineItems(
                items, false, false, false, null, Collections.emptySet(),
                false, false, verified, Collections.singleton("author-10"), true, false, true, false, MODELS, memo));

        assertEquals(Collections.singletonList(quotingVerified), NewXTimelineFilter.filterTimelineItems(
                Collections.singletonList(quotingVerified), false, false, false, null, Collections.emptySet(),
                false, false, verified, Collections.emptySet(), true, true, true, true, MODELS, memo));
    }
}
