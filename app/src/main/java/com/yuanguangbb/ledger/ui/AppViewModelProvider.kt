package com.yuanguangbb.ledger.ui

import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.yuanguangbb.ledger.LedgerApplication
import com.yuanguangbb.ledger.ui.add.AddViewModel
import com.yuanguangbb.ledger.ui.debts.DebtsViewModel
import com.yuanguangbb.ledger.ui.home.HomeViewModel
import com.yuanguangbb.ledger.ui.products.ProductsViewModel
import com.yuanguangbb.ledger.ui.records.RecordsViewModel
import com.yuanguangbb.ledger.ui.report.ReportViewModel
import com.yuanguangbb.ledger.ui.settings.SettingsViewModel
import com.yuanguangbb.ledger.ui.update.UpdateViewModel

private fun CreationExtras.ledgerApp(): LedgerApplication =
    this[APPLICATION_KEY] as LedgerApplication

/** 统一创建 ViewModel，并把 Repository / 设置传进去。 */
object AppViewModelProvider {
    val Factory = viewModelFactory {
        initializer { HomeViewModel(ledgerApp().repository, ledgerApp().settings) }
        initializer { RecordsViewModel(ledgerApp().repository) }
        initializer { AddViewModel(ledgerApp().repository) }
        initializer { ProductsViewModel(ledgerApp().repository) }
        initializer { DebtsViewModel(ledgerApp().repository) }
        initializer { ReportViewModel(ledgerApp().repository) }
        initializer { UpdateViewModel(ledgerApp().settings, ledgerApp().updateChecker) }
        initializer {
            SettingsViewModel(
                repository = ledgerApp().repository,
                settings = ledgerApp().settings,
                backup = ledgerApp().backupManager,
            )
        }
    }
}