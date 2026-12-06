/*
 * Copyright (c) 2023 Auxio Project
 * SortDialog.kt is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
package org.oxycblt.auxio.list.sort

import android.os.Bundle
import android.view.LayoutInflater
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BackportBottomSheetBehavior
import com.google.android.material.bottomsheet.BackportBottomSheetDialog
import org.oxycblt.auxio.databinding.DialogSortBinding
import org.oxycblt.auxio.list.ClickableListListener
import org.oxycblt.auxio.list.adapter.UpdateInstructions
import org.oxycblt.auxio.ui.ViewBindingBottomSheetDialogFragment
import org.oxycblt.auxio.util.systemBarInsetsCompat

abstract class SortDialog :
    ViewBindingBottomSheetDialogFragment<DialogSortBinding>(), ClickableListListener<Sort.Mode> {
    private val modeAdapter = SortModeAdapter(@Suppress("LeakingThis") this)

    abstract fun getInitialSort(): Sort?

    abstract fun applyChosenSort(sort: Sort)

    abstract fun getModeChoices(): List<Sort.Mode>

    override fun onCreateBinding(inflater: LayoutInflater) = DialogSortBinding.inflate(inflater)

    override fun onBindingCreated(binding: DialogSortBinding, savedInstanceState: Bundle?) {
        super.onBindingCreated(binding, savedInstanceState)

        // --- UI SETUP ---
        binding.root.setOnApplyWindowInsetsListener { v, insets ->
            v.updatePadding(bottom = insets.systemBarInsetsCompat.bottom)
            insets
        }
        binding.sortModeRecycler.adapter = modeAdapter
        binding.sortDirectionAsc.setOnClickListener {
            showDirection(Sort.Direction.ASCENDING)
            applyNow()
        }
        binding.sortDirectionDsc.setOnClickListener {
            showDirection(Sort.Direction.DESCENDING)
            applyNow()
        }
        // Whole panel up front, every change is applied as it's made
        (dialog as BackportBottomSheetDialog).behavior.apply {
            skipCollapsed = true
            state = BackportBottomSheetBehavior.STATE_EXPANDED
        }

        // --- STATE SETUP ---
        modeAdapter.update(getModeChoices(), UpdateInstructions.Diff)

        val initial = getInitialSort()
        if (initial != null) {
            modeAdapter.setSelected(initial.mode)
            showDirection(initial.direction)
        }
    }

    override fun onClick(item: Sort.Mode, viewHolder: RecyclerView.ViewHolder) {
        modeAdapter.setSelected(item)
        applyNow()
    }

    private fun applyNow() {
        var sort: Sort = getCurrentSort() ?: return
        if (sort.mode == Sort.Mode.ByShuffle) {
            ShuffleSeed.reroll()
            // Same sort wouldn't notify anyone, so flip the direction to force a refresh
            if (sort == getInitialSort()) {
                sort =
                    sort.copy(
                        direction =
                            if (sort.direction == Sort.Direction.ASCENDING)
                                Sort.Direction.DESCENDING
                            else Sort.Direction.ASCENDING,
                    )
                showDirection(sort.direction)
            }
        } else if (sort == getInitialSort()) return
        applyChosenSort(sort)
    }

    private fun showDirection(direction: Sort.Direction) {
        val binding = requireBinding()
        binding.sortDirectionAsc.isChecked = direction == Sort.Direction.ASCENDING
        binding.sortDirectionDsc.isChecked = direction == Sort.Direction.DESCENDING
    }

    private fun getCurrentSort(): Sort? {
        val binding = requireBinding()
        val mode = modeAdapter.currentMode ?: return null
        val direction =
            if (binding.sortDirectionAsc.isChecked) Sort.Direction.ASCENDING
            else Sort.Direction.DESCENDING
        return Sort(mode, direction)
    }
}
