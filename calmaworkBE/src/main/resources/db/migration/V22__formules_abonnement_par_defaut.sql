-- Formules d'abonnement proposées par défaut (modifiables ensuite par le gérant).
-- INSERT IGNORE : une formule portant déjà ce nom n'est jamais écrasée.
INSERT IGNORE INTO subscription_plans
    (name, description, monthly_price, currency, included_hours, discount_percentage, allowed_room_types,
     max_reservations, terms, active, created_at, updated_at)
VALUES
    ('Pack Solo Révision',
     'Idéal pour réviser seul : 25 % de remise sur les salles individuelles et de révision.',
     80.000, 'TND', NULL, 25.00, 'SALLE_INDIVIDUELLE,SALLE_REVISION', NULL,
     'Abonnement mensuel renouvelable manuellement, réglé auprès de l''agent de paiement. Remise applicable aux salles individuelles et de révision.',
     TRUE, NOW(6), NOW(6)),
    ('Pack Pro Multi-Usages',
     'Pour travailler seul ou en équipe : 25 % de remise sur toutes les salles, y compris réunion et formation.',
     180.000, 'TND', NULL, 25.00,
     'SALLE_INDIVIDUELLE,SALLE_REVISION,SALLE_REUNION,SALLE_FORMATION_GROUPE', NULL,
     'Abonnement mensuel renouvelable manuellement, réglé auprès de l''agent de paiement. Remise applicable à tous les types de salles.',
     TRUE, NOW(6), NOW(6));
