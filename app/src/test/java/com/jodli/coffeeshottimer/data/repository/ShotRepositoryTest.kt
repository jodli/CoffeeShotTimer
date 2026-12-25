package com.jodli.coffeeshottimer.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.jodli.coffeeshottimer.data.database.AppDatabase
import com.jodli.coffeeshottimer.data.model.Bean
import com.jodli.coffeeshottimer.data.model.Shot
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Integration tests for ShotRepository.
 * Tests repository operations with real database interactions.
 */
@RunWith(RobolectricTestRunner::class)
class ShotRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var shotRepository: ShotRepository
    private lateinit var beanRepository: BeanRepository
    private lateinit var testBean: Bean

    @Before
    fun setup() = runTest {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()

        shotRepository = ShotRepository(database.shotDao(), database.beanDao())
        beanRepository = BeanRepository(database.beanDao(), mockk(), mockk(relaxed = true))

        // Create a test bean for shots
        testBean = createTestBean("Test Bean")
        beanRepository.addBean(testBean)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun recordShot_validShot_succeeds() = runTest {
        // Given
        val shot = createTestShot(testBean.id)

        // When
        val result = shotRepository.recordShot(shot)

        // Then
        assertTrue("Recording valid shot should succeed", result.isSuccess)

        val retrievedShot = shotRepository.getShotById(shot.id).getOrNull()
        assertNotNull("Shot should be retrievable after recording", retrievedShot)
        assertEquals("Shot coffee weight in should match", shot.coffeeWeightIn, retrievedShot?.coffeeWeightIn)
        assertEquals("Shot coffee weight out should match", shot.coffeeWeightOut, retrievedShot?.coffeeWeightOut)
    }

    @Test
    fun recordShot_invalidShot_fails() = runTest {
        // Given
        val invalidShot = createTestShot(testBean.id, coffeeWeightIn = -1.0) // Invalid weight

        // When
        val result = shotRepository.recordShot(invalidShot)

        // Then
        assertTrue("Recording invalid shot should fail", result.isFailure)
        assertTrue("Should be validation error", result.exceptionOrNull() is RepositoryException.ValidationError)
    }

    @Test
    fun recordShot_nonExistentBean_fails() = runTest {
        // Given
        val shotWithInvalidBean = createTestShot("non-existent-bean-id")

        // When
        val result = shotRepository.recordShot(shotWithInvalidBean)

        // Then
        assertTrue("Recording shot with non-existent bean should fail", result.isFailure)
        assertTrue("Should be validation error", result.exceptionOrNull() is RepositoryException.ValidationError)
    }

    @Test
    fun recordShot_updatesSuggestedGrinderSetting() = runTest {
        // Given
        val shot = createTestShot(testBean.id, grinderSetting = "16.5")

        // When
        val result = shotRepository.recordShot(shot)

        // Then
        assertTrue("Recording shot should succeed", result.isSuccess)

        val suggestedGrinder = shotRepository.getSuggestedGrinderSetting(testBean.id).getOrNull()
        assertEquals("Suggested grinder setting should reflect latest shot", "16.5", suggestedGrinder)
    }

    @Test
    fun deleteShot_existingShot_succeeds() = runTest {
        // Given
        val shot = createTestShot(testBean.id)
        shotRepository.recordShot(shot)

        // When
        val result = shotRepository.deleteShot(shot)

        // Then
        assertTrue("Deleting existing shot should succeed", result.isSuccess)

        val retrievedShot = shotRepository.getShotById(shot.id).getOrNull()
        assertNull("Shot should not be retrievable after deletion", retrievedShot)
    }

    @Test
    fun deleteShot_nonExistentShot_fails() = runTest {
        // Given
        val nonExistentShot = createTestShot(testBean.id)

        // When
        val result = shotRepository.deleteShot(nonExistentShot)

        // Then
        assertTrue("Deleting non-existent shot should fail", result.isFailure)
        assertTrue("Should be not found error", result.exceptionOrNull() is RepositoryException.NotFoundError)
    }

    @Test
    fun getShotById_existingShot_returnsShot() = runTest {
        // Given
        val shot = createTestShot(testBean.id)
        shotRepository.recordShot(shot)

        // When
        val result = shotRepository.getShotById(shot.id)

        // Then
        assertTrue("Getting existing shot should succeed", result.isSuccess)
        assertEquals("Should return correct shot", shot.coffeeWeightIn, result.getOrNull()?.coffeeWeightIn)
    }

    @Test
    fun getShotById_nonExistentShot_returnsNull() = runTest {
        // When
        val result = shotRepository.getShotById("non-existent-id")

        // Then
        assertTrue("Getting non-existent shot should succeed but return null", result.isSuccess)
        assertNull("Should return null for non-existent shot", result.getOrNull())
    }

    @Test
    fun getShotById_emptyId_fails() = runTest {
        // When
        val result = shotRepository.getShotById("")

        // Then
        assertTrue("Getting shot with empty ID should fail", result.isFailure)
        assertTrue("Should be validation error", result.exceptionOrNull() is RepositoryException.ValidationError)
    }

    @Test
    fun getAllShots_returnsAllShots() = runTest {
        // Given
        val shot1 = createTestShot(testBean.id, coffeeWeightIn = 18.0)
        val shot2 = createTestShot(testBean.id, coffeeWeightIn = 19.0)
        shotRepository.recordShot(shot1)
        shotRepository.recordShot(shot2)

        // When
        val result = shotRepository.getAllShots().first()

        // Then
        assertTrue("Getting all shots should succeed", result.isSuccess)
        val shots = result.getOrNull()
        assertEquals("Should return all shots", 2, shots?.size)
        assertTrue("Should contain shot 1", shots?.any { it.coffeeWeightIn == 18.0 } == true)
        assertTrue("Should contain shot 2", shots?.any { it.coffeeWeightIn == 19.0 } == true)
    }

    @Test
    fun getShotsByBean_returnsCorrectShots() = runTest {
        // Given
        val anotherBean = createTestBean("Another Bean")
        beanRepository.addBean(anotherBean)

        val shotForTestBean = createTestShot(testBean.id, coffeeWeightIn = 18.0)
        val shotForAnotherBean = createTestShot(anotherBean.id, coffeeWeightIn = 19.0)

        shotRepository.recordShot(shotForTestBean)
        shotRepository.recordShot(shotForAnotherBean)

        // When
        val result = shotRepository.getShotsByBean(testBean.id).first()

        // Then
        assertTrue("Getting shots by bean should succeed", result.isSuccess)
        val shots = result.getOrNull()
        assertEquals("Should return only shots for the specified bean", 1, shots?.size)
        assertEquals("Should return the correct shot", 18.0, shots?.first()?.coffeeWeightIn)
    }

    @Test
    fun getShotsByBean_emptyBeanId_fails() = runTest {
        // When
        val result = shotRepository.getShotsByBean("").first()

        // Then
        assertTrue("Getting shots with empty bean ID should fail", result.isFailure)
        assertTrue("Should be validation error", result.exceptionOrNull() is RepositoryException.ValidationError)
    }

    @Test
    fun getShotsByDateRange_returnsCorrectShots() = runTest {
        // Given
        val now = LocalDateTime.now()
        val shot1 = createTestShot(testBean.id, timestamp = now.minusDays(3))
        val shot2 = createTestShot(testBean.id, timestamp = now.minusDays(1))
        val shot3 = createTestShot(testBean.id, timestamp = now.plusDays(1))

        shotRepository.recordShot(shot1)
        shotRepository.recordShot(shot2)
        shotRepository.recordShot(shot3)

        // When
        val result = shotRepository.getShotsByDateRange(
            now.minusDays(2),
            now
        ).first()

        // Then
        assertTrue("Getting shots by date range should succeed", result.isSuccess)
        val shots = result.getOrNull()
        assertEquals("Should return only shots in date range", 1, shots?.size)
        assertEquals("Should return shot2", shot2.id, shots?.first()?.id)
    }

    @Test
    fun getShotsByDateRange_invalidRange_fails() = runTest {
        // Given
        val now = LocalDateTime.now()

        // When
        val result = shotRepository.getShotsByDateRange(now, now.minusDays(1)).first()

        // Then
        assertTrue("Getting shots with invalid date range should fail", result.isFailure)
        assertTrue("Should be validation error", result.exceptionOrNull() is RepositoryException.ValidationError)
    }

    @Test
    fun getFilteredShots_filtersCorrectly() = runTest {
        // Given
        val anotherBean = createTestBean("Another Bean")
        beanRepository.addBean(anotherBean)

        val now = LocalDateTime.now()
        val shot1 = createTestShot(testBean.id, timestamp = now.minusDays(1))
        val shot2 = createTestShot(anotherBean.id, timestamp = now.minusDays(1))
        val shot3 = createTestShot(testBean.id, timestamp = now.minusDays(3))

        shotRepository.recordShot(shot1)
        shotRepository.recordShot(shot2)
        shotRepository.recordShot(shot3)

        // When - filter by bean and date range
        val result = shotRepository.getFilteredShots(
            beanId = testBean.id,
            startDate = now.minusDays(2),
            endDate = now
        ).first()

        // Then
        assertTrue("Getting filtered shots should succeed", result.isSuccess)
        val shots = result.getOrNull()
        assertEquals("Should return only shots matching filters", 1, shots?.size)
        assertEquals("Should return shot1", shot1.id, shots?.first()?.id)
    }

    @Test
    fun getLastShotForBean_returnsCorrectShot() = runTest {
        // Given
        val shot1 = createTestShot(testBean.id, timestamp = LocalDateTime.now().minusHours(2))
        val shot2 = createTestShot(testBean.id, timestamp = LocalDateTime.now().minusHours(1))

        shotRepository.recordShot(shot1)
        shotRepository.recordShot(shot2)

        // When
        val result = shotRepository.getLastShotForBean(testBean.id)

        // Then
        assertTrue("Getting last shot for bean should succeed", result.isSuccess)
        val lastShot = result.getOrNull()
        assertEquals("Should return the most recent shot", shot2.id, lastShot?.id)
    }

    @Test
    fun validateShot_validShot_returnsValid() = runTest {
        // Given
        val validShot = createTestShot(testBean.id)

        // When
        val validationResult = shotRepository.validateShot(validShot)

        // Then
        assertTrue("Valid shot should pass validation", validationResult.isValid)
        assertTrue("Valid shot should have no errors", validationResult.errors.isEmpty())
    }

    @Test
    fun validateShot_invalidShot_returnsInvalid() = runTest {
        // Given
        val invalidShot = createTestShot(testBean.id, coffeeWeightIn = -1.0) // Invalid weight

        // When
        val validationResult = shotRepository.validateShot(invalidShot)

        // Then
        assertFalse("Invalid shot should fail validation", validationResult.isValid)
        assertFalse("Invalid shot should have errors", validationResult.errors.isEmpty())
    }

    @Test
    fun validateShot_nonExistentBean_returnsInvalid() = runTest {
        // Given
        val shotWithInvalidBean = createTestShot("non-existent-bean-id")

        // When
        val validationResult = shotRepository.validateShot(shotWithInvalidBean)

        // Then
        assertFalse("Shot with non-existent bean should fail validation", validationResult.isValid)
        assertTrue(
            "Should have bean existence error",
            validationResult.errors.any { it.contains("does not exist") }
        )
    }

    @Test
    fun getSuggestedGrinderSetting_fromLastShot_returnsCorrectSetting() = runTest {
        // Given
        val shot = createTestShot(testBean.id, grinderSetting = "17.0")
        shotRepository.recordShot(shot)

        // When
        val result = shotRepository.getSuggestedGrinderSetting(testBean.id)

        // Then
        assertTrue("Getting suggested grinder setting should succeed", result.isSuccess)
        assertEquals("Should return last shot's grinder setting", "17.0", result.getOrNull())
    }

    @Test
    fun getSuggestedGrinderSetting_noHistory_returnsNull() = runTest {
        // Given - no shots or grinder settings for the bean

        // When
        val result = shotRepository.getSuggestedGrinderSetting(testBean.id)

        // Then
        assertTrue("Getting suggested grinder setting should succeed", result.isSuccess)
        assertNull("Should return null when no history exists", result.getOrNull())
    }

    /**
     * Helper function to create test beans with default values.
     */
    private fun createTestBean(
        name: String,
        roastDate: LocalDate = LocalDate.now().minusDays(7),
        notes: String = "Test notes",
        isActive: Boolean = true,
        lastGrinderSetting: String? = null
    ): Bean {
        return Bean(
            name = name,
            roastDate = roastDate,
            notes = notes,
            isActive = isActive,
            lastGrinderSetting = lastGrinderSetting
        )
    }

    /**
     * Helper function to create test shots with default values.
     */
    private fun createTestShot(
        beanId: String,
        coffeeWeightIn: Double = 18.0,
        coffeeWeightOut: Double = 36.0,
        extractionTimeSeconds: Int = 25,
        grinderSetting: String = "15.5",
        notes: String = "Test shot",
        timestamp: LocalDateTime = LocalDateTime.now()
    ): Shot {
        return Shot(
            beanId = beanId,
            coffeeWeightIn = coffeeWeightIn,
            coffeeWeightOut = coffeeWeightOut,
            extractionTimeSeconds = extractionTimeSeconds,
            grinderSetting = grinderSetting,
            notes = notes,
            timestamp = timestamp
        )
    }
}
