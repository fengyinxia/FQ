package com.fuck.fanqie.finders;

import com.fuck.fanqie.HookTargets;
import com.fuck.fanqie.cache.TargetScanResult;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.enums.UsingType;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.MethodData;

import java.lang.reflect.Modifier;
import java.util.List;

public class FeatureFinder extends BaseFinder {
    public FeatureFinder(TargetScanResult scanResult) {
        super(scanResult);
    }

    @Override
    public void find(DexKitBridge bridge) {
        findSplashK1Method(bridge);
        findUpdateMethod(bridge);
        findChapterControlMethod(bridge);
        findKmpChapterControlMethods(bridge);
        findCoverTitleRenderMethods(bridge);
        findBookshelfNameMethods(bridge);
        findCoverAbstractBindMethod(bridge);
        findCoverRankDecorateMethod(bridge);
        findCoverLineVisibility(bridge);
    }

    private void findCoverLineVisibility(DexKitBridge bridge) {
        String[][] targets = {
                {HookTargets.KEY_COVER_LINE_VISIBLE_METHOD, "dispatch book cover visible"},
                {HookTargets.KEY_COVER_LINE_INVISIBLE_METHOD, "dispatch book cover invisible"}};
        for (String[] target : targets) {
            try {
                List<MethodData> methods = bridge.findMethod(FindMethod.create()
                        .searchPackages(new String[]{"com.dragon.read.reader.bookcover"})
                        .matcher(MethodMatcher.create().paramCount(0).returnType(Void.TYPE)
                                .addUsingString(target[1])));
                if (methods.size() == 1 && methods.get(0).isMethod()) cacheMethod(target[0], methods.get(0));
                else log(target[0] + " 无法唯一定位，候选数=" + methods.size());
            } catch (Throwable error) { log("查找封面可见性回调失败 " + target[0], error); }
        }
    }

    private void findCoverRankDecorateMethod(DexKitBridge bridge) {
        try {
            List<MethodData> info = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .paramTypes("com.dragon.read.reader.bookcover.BookCoverInfo").returnType(Void.TYPE)
                    .usingStrings("bookinfo:%s", "stack:%s")));
            if (info.size() == 1) cacheMethod(HookTargets.KEY_COVER_INFO_BIND_METHOD, info.get(0));
            else log("封面数据绑定入口无法唯一定位，候选数=" + info.size());
        } catch (Throwable error) { log("查找封面数据绑定入口失败", error); }
        try {
            List<MethodData> scores = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .paramTypes("com.dragon.read.reader.bookcover.c").returnType(Void.TYPE)
                    .addUsingField("Lcom/dragon/read/reader/bookcover/BookCoverInfo;->score:Ljava/lang/String;", UsingType.Read)
                    .usingStrings("本书评分", "score", "read_count")));
            if (scores.size() == 1) cacheMethod(HookTargets.KEY_COVER_SCORE_BIND_METHOD, scores.get(0));
            else log("封面评分绑定入口无法唯一定位，候选数=" + scores.size());
        } catch (Throwable error) { log("查找封面评分绑定入口失败", error); }
        try {
            List<MethodData> methods = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .paramTypes("com.dragon.read.reader.bookcover.c", "java.util.List", "android.content.Context")
                    .returnType(Void.TYPE)
                    .addUsingField("Lcom/dragon/read/reader/bookcover/BookCoverInfo;->dianfengRankLabel:Lreadersaas/com/dragon/read/saas/rpc/model/DianfengRankLabel;", UsingType.Read)
                    .usingStrings("top_book", "show_dianfeng_tag")));
            if (methods.size() == 1) cacheMethod(HookTargets.KEY_COVER_RANK_DECORATE_METHOD, methods.get(0));
            else log("封面榜单装饰入口无法唯一定位，候选数=" + methods.size());
        } catch (Throwable error) { log("查找封面榜单装饰入口失败", error); }
    }

    private void findCoverAbstractBindMethod(DexKitBridge bridge) {
        try {
            List<MethodData> methods = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .paramTypes("com.dragon.read.reader.bookcover.c").returnType(Void.TYPE)
                    .addUsingField("Lcom/dragon/read/reader/bookcover/BookCoverInfo;->abstraction:Ljava/lang/String;", UsingType.Read)
                    .addInvoke("Lcom/dragon/read/widget/MoreActionTextView;->setOnMoreTextClickListener(Lcom/dragon/read/widget/MoreActionTextView$c;)V")));
            if (methods.size() != 1) {
                log("封面简介绑定无法唯一定位，候选数=" + methods.size());
                return;
            }
            cacheMethod(HookTargets.KEY_COVER_ABSTRACT_BIND_METHOD, methods.get(0));
            List<MethodData> lines = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .declaredClass(methods.get(0).getDeclaredClassName())
                    .paramTypes("com.dragon.read.reader.bookcover.c").returnType(Void.TYPE)
                    .addInvoke("Landroid/widget/TextView;->setMaxLines(I)V")));
            if (lines.size() == 1) cacheMethod(HookTargets.KEY_COVER_ABSTRACT_LINES_METHOD, lines.get(0));
            else log("封面简介行数更新无法唯一定位，候选数=" + lines.size());
        } catch (Throwable error) { log("查找封面简介绑定失败", error); }
    }

    private void findBookshelfNameMethods(DexKitBridge bridge) {
        try {
            List<MethodData> sources = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .modifiers(Modifier.STATIC).paramTypes("com.dragon.read.rpc.model.ApiBookInfo")
                    .returnType("com.dragon.read.local.db.entity.Book")
                    .addUsingField("Lcom/dragon/read/rpc/model/ApiBookInfo;->bookName:Ljava/lang/String;", UsingType.Read)
                    .addUsingField("Lcom/dragon/read/local/db/entity/Book;->bookName:Ljava/lang/String;", UsingType.Write)));
            if (sources.size() == 1) cacheMethod(HookTargets.KEY_BOOK_ORIGINAL_CREATE_METHOD, sources.get(0));
            else log("书籍原名观察来源无法唯一定位，候选数=" + sources.size());
            if (sources.size() != 1) throw new IllegalStateException("无法确认原名观察转换器所属类");
            List<MethodData> updates = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .declaredClass(sources.get(0).getDeclaredClassName())
                    .modifiers(Modifier.STATIC).paramTypes("com.dragon.read.local.db.entity.Book", "com.dragon.read.rpc.model.ApiBookInfo")
                    .returnType(Void.TYPE)
                    .addUsingField("Lcom/dragon/read/rpc/model/ApiBookInfo;->bookName:Ljava/lang/String;", UsingType.Read)
                    .addUsingField("Lcom/dragon/read/local/db/entity/Book;->bookName:Ljava/lang/String;", UsingType.Write)));
            if (updates.size() == 1) cacheMethod(HookTargets.KEY_BOOK_ORIGINAL_UPDATE_METHOD, updates.get(0));
            else log("书籍原名更新来源无法唯一定位，候选数=" + updates.size());
        } catch (Throwable error) { log("查找书籍原名观察来源失败", error); }
        try {
            List<MethodData> states = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .declaredClass("com.dragon.read.pages.bookshelf.model.BookshelfModelState")
                    .name("getName").paramCount(0).returnType(String.class)));
            if (states.size() == 1) cacheMethod(HookTargets.KEY_BOOKSHELF_NAME_METHOD, states.get(0));
            else log("书架展示名称无法唯一定位，候选数=" + states.size());
        } catch (Throwable error) { log("查找书架展示名称失败", error); }
        try {
            List<MethodData> formats = bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .modifiers(Modifier.STATIC)
                    .paramTypes("com.dragon.read.pages.bookshelf.model.BookshelfModel", "java.lang.Boolean")
                    .returnType(String.class)
                    .addInvoke("Lcom/dragon/read/pages/bookshelf/model/BookshelfModel;->getBookName()Ljava/lang/String;")
                    .addInvoke("Lcom/dragon/read/pages/bookshelf/model/BookshelfModel;->getBookShortName()Ljava/lang/String;")));
            if (formats.size() == 1) cacheMethod(HookTargets.KEY_BOOKSHELF_FORMAT_NAME_METHOD, formats.get(0));
            else log("书架名称格式器无法唯一定位，候选数=" + formats.size());
        } catch (Throwable error) { log("查找书架名称格式器失败", error); }
    }

    private void findCoverTitleRenderMethods(DexKitBridge bridge) {
        try {
            List<MethodData> sources = bridge.findMethod(FindMethod.create()
                    .matcher(MethodMatcher.create().modifiers(Modifier.STATIC)
                            .paramTypes("com.dragon.read.rpc.model.ApiBookInfo")
                            .returnType("com.dragon.read.reader.bookcover.BookCoverInfo")
                            .addUsingField("Lcom/dragon/read/rpc/model/ApiBookInfo;->bookName:Ljava/lang/String;", UsingType.Read)
                            .addUsingField("Lcom/dragon/read/reader/bookcover/BookCoverInfo;->bookName:Ljava/lang/String;", UsingType.Write)));
            if (sources.size() == 1) cacheMethod(HookTargets.KEY_COVER_ORIGINAL_SOURCE_METHOD, sources.get(0));
            else log("封面原书名来源无法唯一定位，候选数=" + sources.size());
        } catch (Throwable error) {
            log("查找封面原书名来源失败", error);
        }
        try {
            List<MethodData> textMethods = bridge.findMethod(FindMethod.create()
                    .searchPackages(new String[]{"com.dragon.read.reader.bookcover"})
                    .matcher(MethodMatcher.create()
                            .paramTypes("com.dragon.read.reader.bookcover.BookCoverInfo")
                            .returnType(Void.TYPE)
                            .addUsingField("Lcom/dragon/read/reader/bookcover/BookCoverInfo;->bookName:Ljava/lang/String;", UsingType.Read)
                            .addUsingField("Lcom/dragon/read/reader/bookcover/BookCoverInfo;->bookShortName:Ljava/lang/String;", UsingType.Read)
                            .addInvoke("Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V")));
            if (textMethods.size() != 1 || !textMethods.get(0).isMethod()) {
                log("封面文字渲染无法唯一定位，候选数=" + textMethods.size());
                return;
            }
            MethodData textMethod = textMethods.get(0);
            cacheMethod(HookTargets.KEY_COVER_TEXT_RENDER_METHOD, textMethod);

            List<MethodData> imageMethods = bridge.findMethod(FindMethod.create()
                    .matcher(MethodMatcher.create()
                            .declaredClass(textMethod.getDeclaredClassName())
                            .paramTypes("com.dragon.read.reader.bookcover.BookCoverInfo", "boolean")
                            .returnType(Void.TYPE)
                            .addUsingField("Lcom/dragon/read/reader/bookcover/BookCoverInfo;->bookNameUrl:Ljava/lang/String;", UsingType.Read)
                            .addInvoke(textMethod.getDescriptor())));
            if (imageMethods.size() == 1 && imageMethods.get(0).isMethod()) {
                cacheMethod(HookTargets.KEY_COVER_IMAGE_RENDER_METHOD, imageMethods.get(0));
            } else {
                log("封面图片渲染无法唯一定位，候选数=" + imageMethods.size());
            }
        } catch (Throwable throwable) {
            log("查找新版封面书名渲染失败", throwable);
        }
    }

    private void findChapterControlMethod(DexKitBridge bridge) {
        try {
            ClassData authorSayClass = first(bridge.findClass(
                    FindClass.create()
                            .searchPackages(new String[]{"com.dragon.read.social.author.reader"})
                            .matcher(
                                    ClassMatcher.create()
                                            .fieldCount(30, 31)
                                            .addMethod(
                                                    MethodMatcher.create()
                                                            .name("getAuthorRedBackgroundColor")
                                                            .modifiers(Modifier.PRIVATE)
                                                            .paramCount(0)
                                                            .returnType("android.graphics.drawable.Drawable")
                                            )
                            )
            ));
            if (authorSayClass != null) {
                MethodData authorSayMethod = first(bridge.findMethod(
                        FindMethod.create().matcher(
                                MethodMatcher.create()
                                        .declaredClass(authorSayClass.getName())
                                        .name("a")
                                        .paramCount(0)
                                        .returnType("android.view.View")
                        )
                ));
                cacheMethod(HookTargets.KEY_AUTHOR_SAY_METHOD, authorSayMethod);
            }
        } catch (Throwable throwable) {
            log("查找作者说方法失败", throwable);
        }

        try {
            // 新版移除了 bookInfo 检查字符串；专属 AB 配置串仍在热评 View 构建入口。
            List<MethodData> coverMethods = bridge.findMethod(
                    FindMethod.create().matcher(
                            MethodMatcher.create()
                                    .addUsingString("book_cover_hot_comments_v617")
                                    .paramTypes(new String[]{
                                            "com.dragon.read.component.biz.interfaces.NsReaderActivity",
                                            "com.dragon.read.reader.bookcover.BookCoverInfo"})
                                    .addInvoke("Lcom/dragon/read/util/BookUtils;->isPublishBook(Ljava/lang/String;)Z")
                                    .addInvoke("Lcom/dragon/read/util/BookUtils;->isPublishBookGenreType(Ljava/lang/String;)Z")
                    )
            );
            if (coverMethods.isEmpty()) {
                // 保留旧版定位条件；不对多候选盲取第一个。
                coverMethods = bridge.findMethod(
                        FindMethod.create().matcher(
                                MethodMatcher.create()
                                        .usingStrings(new String[]{"bookInfo"})
                                        .addInvoke("Lcom/dragon/read/util/BookUtils;->isPublishBook(Ljava/lang/String;)Z")
                                        .addInvoke("Lcom/dragon/read/util/BookUtils;->isPublishBookGenreType(Ljava/lang/String;)Z")
                        )
                );
            }
            if (coverMethods.size() == 1 && coverMethods.get(0).isMethod()) {
                MethodData cover = coverMethods.get(0);
                cacheMethod(HookTargets.KEY_COVER_HOT_COMMENT_METHOD, cover);
                List<MethodData> epubMethods = bridge.findMethod(FindMethod.create().matcher(
                        MethodMatcher.create().declaredClass(cover.getDeclaredClassName())
                                .paramCount(0).returnType("kotlin.Pair")
                                .addInvoke("Lcom/dragon/read/NsCommonDepend;->isBookCommentCoverEnable()Z")
                                .addInvoke("Lkotlin/Pair;-><init>(Ljava/lang/Object;Ljava/lang/Object;)V")));
                if (epubMethods.size() == 1 && epubMethods.get(0).isMethod()) {
                    cacheMethod(HookTargets.KEY_COVER_EPUB_COMMENT_METHOD, epubMethods.get(0));
                } else {
                    log("EPUB 热评插入入口无法唯一定位，候选数=" + epubMethods.size());
                }
            } else {
                log("封面热门评论入口无法唯一定位，候选数=" + coverMethods.size());
            }
        } catch (Throwable throwable) {
            log("查找封面热门评论控件失败", throwable);
        }

        try {
            MethodData chapterEndControlMethod = first(bridge.findMethod(
                    FindMethod.create()
                            .searchPackages(new String[]{"com.dragon.read.social.comment.reader"})
                            .matcher(
                                    MethodMatcher.create()
                                            .addInvoke("Lcom/dragon/read/base/ui/util/ScreenUtils;->getScreenWidth(Landroid/content/Context;)I")
                            )
            ));
            if (chapterEndControlMethod != null && !chapterEndControlMethod.isMethod()) {
                // 7.3.9.32 命中的是章末控件 View 的构造器；缓存可 Hook 的附着方法。
                chapterEndControlMethod = first(bridge.findMethod(
                        FindMethod.create().matcher(
                                MethodMatcher.create()
                                        .declaredClass(chapterEndControlMethod.getDeclaredClassName())
                                        .name("onAttachedToWindow")
                                        .paramCount(0)
                                        .returnType(Void.TYPE)
                        )
                ));
                if (chapterEndControlMethod == null) {
                    log("章末控件构造器所在类没有 onAttachedToWindow，跳过");
                }
            }
            cacheMethod(HookTargets.KEY_CHAPTER_END_CONTROL_METHOD, chapterEndControlMethod);
        } catch (Throwable throwable) {
            log("查找章末控件失败", throwable);
        }

        try {
            MethodData chapterEndHotCommentMethod = first(bridge.findMethod(
                    FindMethod.create().matcher(
                            MethodMatcher.create()
                                    .usingStrings(new String[]{"章末数据未请求完成，先不展示章末热门书评"})
                                    .paramTypes(new String[]{"java.lang.String"})
                    )
            ));
            cacheMethod(HookTargets.KEY_CHAPTER_END_HOT_COMMENT_METHOD, chapterEndHotCommentMethod);
        } catch (Throwable throwable) {
            log("查找章末热评方法失败", throwable);
        }
    }

    private void findKmpChapterControlMethods(DexKitBridge bridge) {
        try {
            // 该门禁只供阅读器章末作者卡使用；不碰作者主页或全局作者说数据。
            cacheUniqueKmpMethod(HookTargets.KEY_KMP_AUTHOR_SAY_GATE_METHOD,
                    bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                            .declaredClass("com.dragon.read.kmp.community.reader.helper.KmpAuthorSpeakHelper")
                            .paramTypes("com.dragon.read.rpc.model.GetAuthorSpeakData", "java.lang.String")
                            .returnType(Boolean.TYPE)
                            .addUsingField("Lcom/dragon/read/rpc/model/GetAuthorSpeakData;->dataType:Lcom/dragon/read/rpc/model/AuthorSpeakDataType;", UsingType.Read))));
        } catch (Throwable throwable) {
            log("查找 KMP 章末作者说门禁失败", throwable);
        }
        try {
            // 从专属 Compose trace 反查组合卡类型，再沿构造调用查正常/回退工厂。
            // 不直接替换 Composable：那样既不能消除宿主预分配高度，也可能破坏组合状态。
            List<MethodData> content = bridge.findMethod(FindMethod.create()
                    .searchPackages(new String[]{"com.dragon.read.kmp.community.reader.chapterendcard"})
                    .matcher(MethodMatcher.create()
                            .paramTypes("androidx.compose.runtime.Composer", "int").returnType(Void.TYPE)
                            .addUsingString("KmpChapterCombineCard.ChapterCombineContent (KmpChapterCombineCard.kt:")));
            if (content.size() != 1) {
                log("KMP 章末组合卡内容无法唯一定位，候选数=" + content.size());
                return;
            }
            String cardType = content.get(0).getDeclaredClassName();
            // 参数随宿主新增展示配置而变化，只认专属卡片类型的唯一构造器。
            List<MethodData> constructors = bridge.findMethod(FindMethod.create().matcher(
                    MethodMatcher.create().declaredClass(cardType).name("<init>")));
            if (constructors.size() != 1) {
                log("KMP 章末组合卡构造器无法唯一定位，候选数=" + constructors.size());
                return;
            }
            String constructor = constructors.get(0).getDescriptor();
            List<MethodData> fallback = bridge.findMethod(FindMethod.create()
                    .searchPackages(new String[]{"com.dragon.read.kmp.community.reader.dispatcher"})
                    .matcher(MethodMatcher.create().paramCount(1).returnType(cardType).addInvoke(constructor)));
            if (fallback.size() != 1) {
                log("KMP 章末回退工厂无法唯一定位，候选数=" + fallback.size());
                return;
            }
            MethodData fallbackMethod = fallback.get(0);
            cacheMethod(HookTargets.KEY_KMP_CHAPTER_FALLBACK_METHOD, fallbackMethod);
            // 两工厂共用同一章末上下文，正常路径返回卡片接口，可空时才走回退。
            cacheUniqueKmpMethod(HookTargets.KEY_KMP_CHAPTER_CARD_METHOD,
                    bridge.findMethod(FindMethod.create()
                            .searchPackages(new String[]{"com.dragon.read.kmp.community.reader.helper"})
                            .matcher(MethodMatcher.create()
                                    .paramTypes(fallbackMethod.getParamTypeNames().get(0))
                                    .addInvoke(constructor))));
        } catch (Throwable throwable) {
            log("查找 KMP 章末卡片工厂失败", throwable);
        }
    }

    private void cacheUniqueKmpMethod(String key, List<MethodData> methods) {
        if (methods.size() == 1 && methods.get(0).isMethod()
                && !Modifier.isStatic(methods.get(0).getModifiers())) {
            cacheMethod(key, methods.get(0));
        } else {
            log(key + " 无法唯一定位实例方法，候选数=" + methods.size());
        }
    }

    private void findSplashK1Method(DexKitBridge bridge) {
        try {
            // Android 覆写入口名称稳定；AOP/twin 的直接调用关系并不稳定。
            List<MethodData> methods = bridge.findMethod(FindMethod.create().matcher(
                    MethodMatcher.create()
                            .declaredClass("com.dragon.read.pages.splash.SplashActivity")
                            .name("startActivity")
                            .paramTypes("android.content.Intent", "android.os.Bundle")
                            .returnType(Void.TYPE)));
            if (methods.size() == 1 && methods.get(0).isMethod()
                    && !Modifier.isStatic(methods.get(0).getModifiers())) {
                cacheMethod(HookTargets.KEY_SPLASH_K1_METHOD, methods.get(0));
            } else {
                log("启动页覆写跳转入口无法唯一定位，候选数=" + methods.size());
            }
        } catch (Throwable throwable) {
            log("查找启动页跳转方法失败", throwable);
        }
    }

    private void findUpdateMethod(DexKitBridge bridge) {
        try {
            // 旧版 MSG_CANCEL_PROGRESS 字符串已移除，当前更新消息由 z$b.handleMessage 处理。
            MethodData updateMethod = first(bridge.findMethod(
                    FindMethod.create().matcher(
                            MethodMatcher.create()
                                    .declaredClass("com.ss.android.update.z$b")
                                    .name("handleMessage")
                                    .paramTypes(new String[]{"android.os.Message"})
                                    .returnType(Void.TYPE)
                    )
            ));
            if (updateMethod == null) {
                updateMethod = first(bridge.findMethod(
                        FindMethod.create().matcher(
                                MethodMatcher.create()
                                        .paramTypes(new String[]{"android.os.Message"})
                                        .addUsingString("from MSG_CANCEL_PROGRESS")
                                        .addUsingString("reason_alpha_pkg_update_bg_download")
                        )
                ));
            }
            cacheMethod(HookTargets.KEY_UPDATE_METHOD, updateMethod);
        } catch (Throwable throwable) {
            log("查找更新处理方法失败", throwable);
        }

        try {
            MethodData checkUpdateMethod = first(bridge.findMethod(
                    FindMethod.create().matcher(
                            MethodMatcher.create()
                                    .paramTypes(new String[]{"boolean"})
                                    .returnType(Boolean.TYPE)
                                    .addUsingString("https://ichannel.snssdk.com/check_version/v7/")
                                    .addUsingString("check_fail")
                                    .addUsingString("check")
                    )
            ));
            cacheMethod(HookTargets.KEY_CHECK_UPDATE_METHOD, checkUpdateMethod);
        } catch (Throwable throwable) {
            log("查找检查更新方法失败", throwable);
        }
    }

}
