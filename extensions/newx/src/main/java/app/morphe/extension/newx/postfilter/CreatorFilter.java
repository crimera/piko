// SPDX-License-Identifier: MIT
// Copyright (c) 2026 Creator Filter contributors. See NOTICE for the full license.
// Adapted for NewX, omitting model scoring and timed audio cues.
// https://github.com/max-chad/creator-filter/blob/68ba7a68fccd491d34a9d30667cd1fe1b877a70f/src/main/java/creatorfilter/CreatorFilter.java
package app.morphe.extension.newx.postfilter;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** Suggests reasons to review the author's own text. Never infers a financial relationship. */
public final class CreatorFilter {
    public static final int MAX_TEXT_LENGTH = 4096;

    private CreatorFilter() {}

    public enum Reason { KEEP, DISCLOSURE, AFFILIATE, OFFER, SELF_PROMOTION }

    private static final Pattern INVISIBLE = Pattern.compile("\\p{Cf}+");
    private static final Pattern SPACE = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern LINK = Pattern.compile("(?:https?://|www\\.)\\S+");
    private static final Pattern QUOTE = Pattern.compile(
            "\"[^\"]*\"|«[^«»]*»|“[^“”]*”|„[^„“]*“|(?<![\\p{L}\\p{N}])'[^']+'");
    private static final Pattern OPEN_QUOTE = Pattern.compile("[\"«»“”„]|(?<![\\p{L}\\p{N}])'");
    private static final Pattern CAUTION = terms(
            "scams?|scammers?|fraud|phishing|beware|warning|fake|(?:don't|do not|never) (?:buy|use|click|trust)"
            + "|not (?:an? )?(?:paid |affiliate )?(?:ad|advertisement|sponsored|sponsor|partnership|link|promo|affiliate)"
            + "|(?:no|without) (?:affiliate links?|sponsorship|ads)|#notanad|isn't sponsored|wasn't sponsored"
            + "|paid (?:for this |for it )?myself|with my own money|what does|why does|is this|asked whether"
            + "|expired|didn't work|doesn't work|(?:no one|nobody|never) paid (?:me|us)|hashtags?|хештег[а-я]*|пометк[а-я]+"
            + "|мошенни[кц][а-я]*|скам|обман|развод|фишинг|осторожно|поддельн[а-я]+|не ведитесь"
            + "|не (?:покупайте|используйте|переходите|реклама|спонсировано|партнерская|платное|платил[аи]?|платят|сработал[а-я]*)"
            + "|#нереклама|без рекламы|не является рекламой|за свои деньги|что значит|что такое|зачем");
    private static final Pattern DISCLOSURE = terms(
            "#(?:ad|sponsored|paidad|paidpartnership|реклама|спонсировано|партнерскийматериал)"
            + "|^(?:ad:|sponsored by|paid partnership|paid promotion|реклама[.:!]|партнерский материал)"
            + "|(?:this|today's|my|our) (?:video|episode|post|thread|review|tweet|show|podcast|stream) "
            + "(?:is |was )?(?:sponsored by|brought to you by|contains paid promotion)"
            + "|for sponsoring (?:this|my|today's)|(?:our|today's) sponsor|(?:in |a )paid partnership with"
            + "|^this is an ad for|paid (?:me|us) (?:to (?:post|review|promote|share|feature|mention|show)|for this (?:post|video|review))"
            + "|in exchange for (?:this|a) (?:review|post|video|mention)"
            + "|на правах рекламы|платное партнерство с|при поддержке спонсора|спонсор (?:этого |нашего )?"
            + "(?:ролика|видео|выпуска|поста|подкаста|стрима)|(?:видео|выпуск|ролик) (?:спонсирован|спонсировано)"
            + "|за спонсорство|(?:видео|пост|обзор|ролик|публикацию) оплатил[аи]?|(?:создан|подготовлен|снят)[ао]? при поддержке"
            + "|erid\\s*[:=]\\s*[a-z0-9_-]{6,}");
    private static final Pattern AFFILIATE = terms(
            "(?:my|our) (?:affiliate|referral) (?:links?|code)|(?:i|we) (?:may |will )?(?:earn|get|receive) "
            + "(?:a |an )?(?:small cut|(?:small |affiliate )?commission)|affiliate links? below"
            + "|(?:моя|моей|мою|нашей|нашу) (?:партнерск|реферальн)[а-я]+ ссылк[а-я]+"
            + "|(?:получаю|получу|получим|получаем) (?:небольшую )?комиссию|(?:мне|нам) платят за кажд[а-я]+");
    private static final Pattern SELF = terms(
            "(?:(?:i|we) (?:just )?(?:launched|published|released|built) (?:my|our|an?)"
            + "|(?:try|download|buy|join|subscribe to|check out) (?:my|our)) (?:new |own |open[- ]source )?"
            + "(?:app|book|product|course|newsletter|project|plugin|tool|game)"
            + "|(?:my|our) (?:app|newsletter|shop|store|course) [^.!?]{0,40}is (?:live|out|available)"
            + "|(?:sign up for|join) (?:my|our) beta|for sale on (?:my|our) site"
            + "|(?:(?:выпустил|запустил|создал|опубликовал)(?:а|и)? (?:свой |свое |свою )?"
            + "|(?:попробуйте|скачайте|купите) (?:мой|мое|наше|наш|мою|нашу) )"
            + "(?:новый |новую |новое )?(?:курс|книгу|приложение|проект|игру|плагин|бота)"
            + "|(?:мой|наш) (?:сервис|канал|продукт|курс)|для своего канала");
    private static final Pattern PERSONAL_CODE = terms(
            "(?:use|enter|with|redeem) (?:my|our) (?:promo code|discount code|coupon)"
            + "|my invite code [a-z0-9_-]+ (?:gives|gets|unlocks)"
            + "|(?:enter|use|redeem) (?:my |our )?(?:discount |promo )?code [a-z_-]*[0-9][a-z0-9_-]*"
            + "|по (?:моему|нашему) промокоду|по промокоду [a-zа-я_-]*[0-9][a-zа-я0-9_-]*"
            + "|(?:введите|вводите|используйте) (?:мой|наш) (?:купон|промокод)");
    private static final Pattern ACTION = terms(
            "(?:use|enter) (?:my |our |the )?(?:promo |discount |coupon )?code|with (?:my|our) code"
            + "|(?:buy|shop|order|sign up|subscribe) (?:now|today)"
            + "|(?:use|click|follow|visit|through|via|with) (?:my|our|the) link|at checkout|link in (?:my )?bio"
            + "|купите|покупайте|закажите|заказывайте|переходите|получите|забирайте|успейте|оформите|жмите"
            + "|(?:используйте|введите) промокод|по моей ссылке|с моим (?:кодом|промокодом|promo code)");
    private static final Pattern INCENTIVE = terms(
            "\\d{1,3} ?%|discount|(?<!feel )free|cashback|exclusive offer|скидк[а-я]+|бесплатн[а-я]+|кешбэк|бонус[а-я]*|подарок");

    private static Pattern terms(String options) {
        return Pattern.compile("(?<![\\p{L}\\p{N}_])(?:" + options + ")(?![\\p{L}\\p{N}_])");
    }

    public static Reason detect(String text) {
        // shortcut: skip oversized posts, add chunking only with tests for cross-chunk context.
        if (text == null || text.isEmpty() || text.length() > MAX_TEXT_LENGTH) return Reason.KEEP;
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replace('ё', 'е').replace('’', '\'').replace('‘', '\'');
        s = INVISIBLE.matcher(s).replaceAll("");
        s = SPACE.matcher(LINK.matcher(s).replaceAll(" ")).replaceAll(" ").trim();
        if (s.isEmpty() || s.startsWith(">") || CAUTION.matcher(s).find()) return Reason.KEEP;
        String own = QUOTE.matcher(s).replaceAll(" ").trim();
        if (own.isEmpty() || OPEN_QUOTE.matcher(own).find()) return Reason.KEEP;
        if (DISCLOSURE.matcher(own).find()) return Reason.DISCLOSURE;
        if (AFFILIATE.matcher(own).find()) return Reason.AFFILIATE;
        if (SELF.matcher(own).find()) return Reason.SELF_PROMOTION;
        if (PERSONAL_CODE.matcher(own).find()
                || (ACTION.matcher(own).find() && INCENTIVE.matcher(own).find())) return Reason.OFFER;
        return Reason.KEEP;
    }
}
