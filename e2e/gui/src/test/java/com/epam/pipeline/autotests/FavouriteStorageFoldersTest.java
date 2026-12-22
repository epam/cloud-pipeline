/*
 * Copyright 2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.epam.pipeline.autotests;

import com.codeborne.selenide.Selenide;
import com.epam.pipeline.autotests.ao.AllStoragesAO;
import com.epam.pipeline.autotests.ao.NavigationHomeAO.DataPanelAO;
import com.epam.pipeline.autotests.ao.StorageContentAO;
import com.epam.pipeline.autotests.mixins.StorageHandling;
import com.epam.pipeline.autotests.utils.C;
import com.epam.pipeline.autotests.utils.TestCase;
import com.epam.pipeline.autotests.utils.Utils;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.codeborne.selenide.Selenide.webdriver;
import static com.codeborne.selenide.WebDriverConditions.urlContaining;
import static java.lang.String.format;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.testng.Assert.assertTrue;

/**
 * Favourite storage folders (issue 5171): the star to the left of the storage path adds the current folder, or the
 * storage at its root, to the favourites; favourites go on top of the "All storages" page and of the Dashboard
 * "Data" widget, and a favourite folder has a star on its icon.
 * The favourites are kept in the browser ({@code localStorage}, key {@code favourites}): the test clears that key
 * before and after itself, so it starts with no favourites as the cases require and leaves none behind.
 */
public class FavouriteStorageFoldersTest extends AbstractBfxPipelineTest implements StorageHandling {

    private static final String FAVOURITES_KEY = "favourites";
    private static final String FOLDER_1 = "folder1";
    private static final String FOLDER_2 = "folder2";
    private static final String RESULTS = "results";
    // the page size of the Dashboard "Data" widget (MyDataPanel.js)
    private static final int DATA_PAGE_SIZE = 10;

    private final String suffix = String.valueOf(Utils.randomSuffix());
    private final String storage1 = "fav-storage-" + suffix;
    private final String storageA = "fav-storage-a-" + suffix;
    private final String bucketA = "fav-bucket-a-" + suffix;
    private final String storageB = "fav-storage-b-" + suffix;
    private final String storage3 = "fav-dashboard-" + suffix;

    @BeforeClass
    public void clearFavourites() {
        removeFavourites();
    }

    @AfterClass(alwaysRun = true)
    public void cleanUp() {
        // each step on its own: a failed test may leave any of these, and one failing step must not keep the
        // others from running
        safely(Selenide::refresh);
        for (final String storage : Arrays.asList(storage1, storageA, storageB, storage3)) {
            safely(() -> library().removeStorageIfExists(storage));
        }
        safely(this::removeFavourites);
    }

    @Test(priority = 1)
    @TestCase({"5171_1"})
    public void addFolderToFavourites() {
        createStorage(storage1)
                .createFolder(FOLDER_1)
                .validateElementIsPresent(FOLDER_1)
                .cd(FOLDER_1)
                .createFolder(FOLDER_2)
                .validateElementIsPresent(FOLDER_2);

        library()
                .selectStorage(storage1)
                .validatePathFavouriteStar(false)
                .cd(FOLDER_1)
                .validatePathEndsWith(FOLDER_1)
                .validatePathFavouriteStar(false)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(true)
                .validatePathIsNotInEditMode()
                .cd(FOLDER_2)
                .validatePathEndsWith(FOLDER_2)
                .validatePathFavouriteStar(false)
                // the path changes before the listing: the ".." row of folder1, which is the root, is checked
                // otherwise. folder2 is empty, so its listing has no folder2 row
                .validateElementNotPresent(FOLDER_2)
                .validateItemIconFavourite("..", false)
                .cd("..")
                .validatePathEndsWith(FOLDER_1)
                .validatePathFavouriteStar(true)
                .navigateToStorageRoot()
                .validateItemIconFavourite(FOLDER_1, true)
                .validateFavouriteIconsCount(1)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(true);

        home().dataPanel()
                .validateFavourite(storage1, true);

        library()
                .selectStorage(storage1)
                .validatePathFavouriteStar(true)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(false);
        library()
                .selectStorage(storage1)
                .cd(FOLDER_1)
                .validatePathEndsWith(FOLDER_1)
                .validatePathFavouriteStar(true)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(false)
                .navigateToStorageRoot()
                .validateItemIconFavourite(FOLDER_1, false)
                .validateFavouriteIconsCount(0);

        library().removeStorage(storage1);
    }

    @Test(priority = 2)
    @TestCase({"5171_2"})
    public void favouritesOnTopOfAllStorages() {
        removeFavourites();
        library()
                .clickOnCreateStorageButton()
                .setStoragePath(bucketA)
                .setAlias(storageA)
                .ok()
                .checkStorageCreation(storageA, () -> library()
                        .clickOnCreateStorageButton()
                        .setStoragePath(bucketA)
                        .setAlias(storageA)
                        .ok());
        library()
                .selectStorage(storageA)
                .createFolder(RESULTS)
                .validateElementIsPresent(RESULTS);
        createStorage(storageB);

        library()
                .selectStorage(storageA)
                .cd(RESULTS)
                .validatePathEndsWith(RESULTS)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(true);
        library()
                .selectStorage(storageB)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(true);

        final String resultsRow = storageA + "/" + RESULTS;
        allStorages()
                .validateRowNameAt(0, resultsRow)
                .validateFolderIcon(resultsRow)
                .validateRowNameAt(1, storageB)
                .validateFavouriteStar(resultsRow, true)
                .validateFavouriteStar(storageB, true)
                .validateFavouriteRowsCount(2)
                .open(resultsRow)
                .validateHeader(storageA)
                .validatePathEndsWith(RESULTS);
        webdriver().shouldHave(urlContaining("path=" + RESULTS));

        allStorages()
                .search(storageA)
                .validateRowsAre(resultsRow, storageA)
                .search(bucketA)
                .validateRowsAre(resultsRow, storageA)
                .clearSearch()
                .setShowOnlyFavourites(true)
                .validateRowsAre(resultsRow, storageB);

        library()
                .selectStorage(storageB)
                .validatePathFavouriteStar(true)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(false);
        final AllStoragesAO withoutStorageB = allStorages()
                .validateRowNameAt(0, resultsRow)
                .validateRowNameAtIsNot(1, storageB)
                .validateFavouriteRowsCount(1)
                .search(storageB)
                .validateFavouriteStar(storageB, false)
                .clearSearch();
        withoutStorageB
                .setShowOnlyFavourites(true)
                .validateRowsAre(resultsRow);

        library()
                .selectStorage(storageA)
                .cd(RESULTS)
                .validatePathFavouriteStar(true)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(false);
        allStorages()
                .setShowOnlyFavourites(true)
                .validateEmptyWithNoFavourites();

        library().allPipelines();
        AllStoragesAO.validateNoShowOnlyFavouritesCheckbox();

        library().removeStorage(storageA);
        library().removeStorage(storageB);
    }

    @Test(priority = 3)
    @TestCase({"5171_3"})
    public void favouriteFoldersInDashboard() {
        removeFavourites();
        createStorage(storage3)
                .createFolder(FOLDER_1)
                .validateElementIsPresent(FOLDER_1)
                .cd(FOLDER_1)
                .createFolder(FOLDER_2)
                .validateElementIsPresent(FOLDER_2)
                .cd(FOLDER_2)
                .validatePathEndsWith(FOLDER_2)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(true);

        final DataPanelAO data = home().dataPanel();
        final String paged = storageBeyondFirstPage(data);
        data.search(paged)
                .validateFavourite(paged, false)
                .clickStar(paged)
                .validateFavourite(paged, true)
                .clearSearch();

        final String folderPath = format("%s://%s/%s/%s",
                C.STORAGE_PREFIX, Utils.storagePath(storage3), FOLDER_1, FOLDER_2);
        Selenide.refresh();
        home().dataPanel()
                .validateCardAt(0, FOLDER_2)
                .validateCardPath(FOLDER_2, folderPath)
                .validateCardAt(1, paged)
                .validateFavourite(FOLDER_2, true)
                .validateFavourite(paged, true)
                .open(FOLDER_2)
                .validateHeader(storage3)
                .validatePathEndsWith(FOLDER_2)
                .validatePathFavouriteStar(true)
                .clickPathFavouriteStar()
                .validatePathFavouriteStar(false);

        home().dataPanel()
                .validateNoCard(FOLDER_2)
                .validateCardAt(0, paged)
                .search(paged)
                .clickStar(paged)
                .validateFavourite(paged, false)
                .clearSearch();

        library().removeStorage(storage3);
    }

    /**
     * A storage whose card is not among the first {@value #DATA_PAGE_SIZE} of the widget: the first title past
     * them that no other card shown has, as the card is found by its title.
     */
    private String storageBeyondFirstPage(final DataPanelAO data) {
        data.showAtLeast(DATA_PAGE_SIZE * 2);
        final List<String> titles = data.cardTitles();
        assertTrue(titles.size() > DATA_PAGE_SIZE, format("5171_3 needs more than %d storages in the Data widget, "
                + "it shows %d", DATA_PAGE_SIZE, titles.size()));
        return titles.subList(DATA_PAGE_SIZE, titles.size()).stream()
                .filter(title -> Collections.frequency(titles, title) == 1)
                .filter(title -> !Arrays.asList(FOLDER_2, storage1, storageA, storageB, storage3).contains(title))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No storage with a unique name past the first page "
                        + "of the Data widget"));
    }

    private AllStoragesAO allStorages() {
        return library().allStorages();
    }

    private void removeFavourites() {
        Selenide.executeJavaScript("window.localStorage.removeItem(arguments[0]);", FAVOURITES_KEY);
        Selenide.refresh();
        Utils.sleep(3, SECONDS);
    }

    private void safely(final Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | AssertionError e) {
            System.out.println("FavouriteStorageFoldersTest cleanup step failed: " + e.getMessage());
        }
    }
}
