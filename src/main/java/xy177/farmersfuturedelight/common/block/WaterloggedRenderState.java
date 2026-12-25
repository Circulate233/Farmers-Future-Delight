package xy177.farmersfuturedelight.common.block;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import net.minecraftforge.common.property.ExtendedBlockState.ExtendedStateImplementation;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.common.property.IUnlistedProperty;

import java.util.Map;
import java.util.Optional;

/** One render call. Never share fluid data between positions, layers or mesh workers. */
final class WaterloggedRenderState {
    private static final IUnlistedProperty<?>[] KEYS = WaterloggedPlantFluid.extendedProperties();

    private IExtendedBlockState state;
    private ImmutableList<Map.Entry<IUnlistedProperty<?>, Optional<?>>> entries;
    private ImmutableMap.Builder<IUnlistedProperty<?>, Optional<?>> pending;
    private int index;

    WaterloggedRenderState(IExtendedBlockState state) {
        this.state = state;
        // Never unwrap a CTM state or bypass a mod's withProperty implementation.
        if (state.getClass() == ExtendedStateImplementation.class
                && state.getClean() == state) {
            ImmutableMap<IUnlistedProperty<?>, Optional<?>> properties = state.getUnlistedProperties();
            if (properties.size() == KEYS.length) {
                entries = properties.entrySet().asList();
                pending = ImmutableMap.builder();
            }
        }
    }

    <T> WaterloggedRenderState withProperty(IUnlistedProperty<T> property, T value) {
        if (pending != null) {
            // Forge preserves iteration order. Require the exact FFD keys in declaration
            // order and empty slots, otherwise replay the prefix through Forge as well.
            if (index < entries.size()) {
                Map.Entry<IUnlistedProperty<?>, Optional<?>> entry = entries.get(index);
                if (KEYS[index] == property && entry.getKey() == property && !entry.getValue().isPresent()
                        && value != null && property.isValid(value)) {
                    pending.put(property, Optional.of(value));
                    index++;
                    return this;
                }
            }
            replay(pending.build());
        }
        state = state.withProperty(property, value);
        return this;
    }

    IExtendedBlockState build() {
        if (pending == null) {
            return state;
        }
        ImmutableMap<IUnlistedProperty<?>, Optional<?>> values = pending.build();
        if (index == entries.size()) {
            try {
                // Use Forge's actual constructor, including VintageFix's FastMap init hook.
                // Pass the same listed map, lookup table and clean state as withProperty.
                ExtendedStateImplementation clean = (ExtendedStateImplementation) state;
                return new ExtendedStateImplementation(clean.getBlock(), clean.getProperties(), values,
                        clean.getPropertyValueTable(), clean);
            } catch (RuntimeException | LinkageError unavailable) {
                // A transformed runtime can make the constructor or table inaccessible.
            }
        }
        replay(values);
        return state;
    }

    private void replay(ImmutableMap<IUnlistedProperty<?>, Optional<?>> values) {
        pending = null;
        for (Map.Entry<IUnlistedProperty<?>, Optional<?>> entry : values.entrySet()) {
            apply(entry.getKey(), entry.getValue().get());
        }
    }

    private <T> void apply(IUnlistedProperty<T> property, Object value) {
        state = state.withProperty(property, property.getType().cast(value));
    }
}
