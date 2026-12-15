package com.moredr.reviewcheck.github;

import com.moredr.reviewcheck.github.RepoFilePicker.TreeEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepoFilePickerTest {

    private static final String SRC = "src/main/java/com/shop/";

    private static TreeEntry file(String path) {
        return new TreeEntry(path, 1000);
    }

    private static List<String> paths(List<TreeEntry> entries) {
        return entries.stream().map(TreeEntry::path).toList();
    }

    @Test
    void readmeAndBuildFilesComeBeforeSourceAndTestsComeLast() {
        List<String> ordered = paths(RepoFilePicker.order(List.of(
                file("src/test/java/com/shop/OrderServiceTest.java"),
                file(SRC + "order/OrderService.java"),
                file("build.gradle"),
                file("README.md"))));

        assertEquals(List.of("README.md", "build.gradle", SRC + "order/OrderService.java",
                "src/test/java/com/shop/OrderServiceTest.java"), ordered);
    }

    @Test
    void everyFeatureGetsAFileBeforeAnyFeatureGetsItsSecond() {
        // admin 기능에 파일이 많아도, 뒤쪽 기능(payment, user)이 앞 몇 개 안에 들어와야 한다
        List<TreeEntry> files = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            files.add(file(SRC + "admin/AdminThing" + i + ".java"));
        }
        files.add(file(SRC + "payment/PaymentService.java"));
        files.add(file(SRC + "user/UserService.java"));

        List<String> firstThree = paths(RepoFilePicker.order(files)).subList(0, 3);

        assertTrue(firstThree.contains(SRC + "payment/PaymentService.java"));
        assertTrue(firstThree.contains(SRC + "user/UserService.java"));
    }

    @Test
    void coreLogicComesBeforeValueOnlyFilesInsideAFeature() {
        List<String> ordered = paths(RepoFilePicker.order(List.of(
                file(SRC + "order/dto/OrderResponse.java"),
                file(SRC + "order/OrderException.java"),
                file(SRC + "order/Order.java"),
                file(SRC + "order/OrderController.java"))));

        assertEquals(SRC + "order/OrderController.java", ordered.get(0));
        assertEquals(SRC + "order/Order.java", ordered.get(1));
    }

    @Test
    void manyModuleBuildFilesDoNotCrowdOutSourceCode() {
        // 멀티 모듈: 모듈 12개마다 pom.xml, Dockerfile 이 있어도 소스 코드가 앞쪽 자리에 들어와야 한다
        List<TreeEntry> files = new ArrayList<>();
        files.add(file("pom.xml"));
        for (int i = 0; i < 12; i++) {
            files.add(file("module" + i + "/pom.xml"));
            files.add(file("module" + i + "/Dockerfile"));
        }
        files.add(file("module0/src/main/java/com/shop/order/OrderService.java"));

        List<String> ordered = paths(RepoFilePicker.order(files));

        assertEquals("pom.xml", ordered.get(0));
        assertEquals("module0/src/main/java/com/shop/order/OrderService.java",
                ordered.get(RepoFilePicker.MAX_LEADING_KEY_FILES));
    }

    @Test
    void layerFoldersBelongToTheirFeature() {
        assertEquals("src/main/java/com/shop/order", RepoFilePicker.featureGroup(SRC + "order/dto/OrderDto.java"));
        assertEquals("src/main/java/com/shop/order", RepoFilePicker.featureGroup(SRC + "order/service/OrderService.java"));
        assertEquals("src/main/java/com/shop/order", RepoFilePicker.featureGroup(SRC + "order/Order.java"));
    }

    @Test
    void skipsBuildOutputLockFilesAndLargeFiles() {
        assertFalse(RepoFilePicker.isReadable(file("build/classes/App.class")));
        assertFalse(RepoFilePicker.isReadable(file("package-lock.json")));
        assertFalse(RepoFilePicker.isReadable(new TreeEntry(SRC + "Big.java", 200_000)));
        assertTrue(RepoFilePicker.isReadable(file(SRC + "order/OrderService.java")));
    }

    @Test
    void keepsEveryFileExactlyOnce() {
        List<TreeEntry> files = List.of(
                file("README.md"), file(SRC + "a/AService.java"), file(SRC + "a/ADto.java"),
                file(SRC + "b/BController.java"), file("src/main/resources/templates/index.html"));
        assertEquals(files.size(), RepoFilePicker.order(files).size());
        assertTrue(RepoFilePicker.order(files).containsAll(files));
    }
}
