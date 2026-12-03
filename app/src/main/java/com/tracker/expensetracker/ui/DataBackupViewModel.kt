package com.tracker.expensetracker.ui

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.tracker.expensetracker.ExpenseTrackerApplication
import com.tracker.expensetracker.R
import com.tracker.expensetracker.data.backup.BackupTooLargeException
import com.tracker.expensetracker.data.backup.DataBackupRepository
import com.tracker.expensetracker.data.backup.InvalidBackupException
import com.tracker.expensetracker.data.backup.PreparedRestore
import com.tracker.expensetracker.data.backup.RestorePreview
import com.tracker.expensetracker.data.backup.UnsupportedBackupVersionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException

data class DataBackupUiState(
    val busy: Boolean = false,
    @param:StringRes val message: Int? = null,
    val restored: DataBackupRepository.RestoreResult? = null,
    val shareDocument: BackupShareDocument? = null,
    val restorePreview: RestorePreview? = null,
    val restoreNeedsReview: Boolean = false,
)

data class BackupShareDocument(val uri: Uri, val mimeType: String)

class DataBackupViewModel(private val repository: DataBackupRepository) : ViewModel() {
    private val _state = MutableStateFlow(DataBackupUiState())
    val state = _state.asStateFlow()

    // Keep the passphrase across rotation while the picker is open, never in saved state.
    private var pendingPassphrase: CharArray? = null
    private var preparedRestore: PreparedRestore? = null

    fun prepareBackup(passphrase: String) {
        pendingPassphrase?.fill('\u0000')
        pendingPassphrase = passphrase.toCharArray()
    }

    fun onBackupDestination(destination: Uri?) {
        val passphrase = pendingPassphrase
        pendingPassphrase = null
        when {
            destination == null -> passphrase?.fill('\u0000')
            passphrase == null -> showMessage(R.string.backup_passphrase_required_again)
            else -> perform(passphrase) {
                repository.saveBackup(destination, passphrase)
                DataBackupUiState(message = R.string.backup_saved)
            }
        }
    }

    fun saveCsv(destination: Uri?) {
        if (destination == null) return
        perform {
            repository.saveCsv(destination)
            DataBackupUiState(message = R.string.backup_csv_saved)
        }
    }

    fun shareCsv() = perform {
        DataBackupUiState(shareDocument = BackupShareDocument(repository.createShareableCsv(), "text/csv"))
    }

    fun shareBackup(passphrase: String) {
        val password = passphrase.toCharArray()
        perform(password) {
            DataBackupUiState(
                shareDocument = BackupShareDocument(repository.createShareableBackup(password), "application/json")
            )
        }
    }

    fun previewRestore(source: Uri, passphrase: String) {
        val password = passphrase.toCharArray()
        perform(password) {
            val prepared = repository.prepareRestore(source, password)
            preparedRestore = prepared
            DataBackupUiState(restorePreview = prepared.preview)
        }
    }

    internal fun confirmRestore(mode: DataBackupRepository.RestoreMode) {
        val prepared = preparedRestore ?: return
        preparedRestore = null
        perform {
            when (val outcome = repository.restoreBackup(prepared, mode)) {
                is DataBackupRepository.RestoreOutcome.Applied -> DataBackupUiState(restored = outcome.result)
                is DataBackupRepository.RestoreOutcome.ReviewAgain -> {
                    preparedRestore = outcome.prepared
                    DataBackupUiState(restorePreview = outcome.prepared.preview, restoreNeedsReview = true)
                }
            }
        }
    }

    fun dismissRestorePreview() {
        preparedRestore = null
        _state.update { it.copy(restorePreview = null) }
    }

    fun showMessage(@StringRes message: Int) {
        _state.value = DataBackupUiState(message = message)
    }

    fun clearMessage() {
        _state.update { it.copy(message = null, restored = null) }
    }

    fun clearShareDocument() {
        _state.update { it.copy(shareDocument = null) }
    }

    override fun onCleared() {
        pendingPassphrase?.fill('\u0000')
        pendingPassphrase = null
        preparedRestore = null
    }

    private fun perform(
        passphrase: CharArray? = null,
        work: suspend () -> DataBackupUiState,
    ) {
        if (_state.value.busy) {
            passphrase?.fill('\u0000')
            return
        }
        _state.value = DataBackupUiState(busy = true)
        viewModelScope.launch {
            try {
                _state.value = work()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = when (error) {
                    is GeneralSecurityException -> R.string.backup_authentication_failed
                    is InvalidBackupException -> R.string.backup_invalid
                    is UnsupportedBackupVersionException -> R.string.backup_unsupported_version
                    is BackupTooLargeException -> R.string.backup_too_large
                    else -> R.string.backup_io_failed
                }
                showMessage(message)
            } finally {
                passphrase?.fill('\u0000')
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as ExpenseTrackerApplication
                DataBackupViewModel(app.container.dataBackupRepository)
            }
        }
    }
}
